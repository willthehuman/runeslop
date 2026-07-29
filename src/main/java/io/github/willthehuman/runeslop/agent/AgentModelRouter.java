package io.github.willthehuman.runeslop.agent;

import io.github.willthehuman.runeslop.ModelLane;
import io.github.willthehuman.runeslop.ModelProvider;
import io.github.willthehuman.runeslop.RuneSlopConfig;
import io.github.willthehuman.runeslop.llm.LlmCallback;
import io.github.willthehuman.runeslop.llm.LlmHttpClient;
import io.github.willthehuman.runeslop.llm.LlmResponse;
import io.github.willthehuman.runeslop.llm.LlmToolCall;
import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.ConversationLine;
import io.github.willthehuman.runeslop.sim.ConversationTurnRequest;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import io.github.willthehuman.runeslop.sim.SimulationEngine;
import io.github.willthehuman.runeslop.sim.SocialRequestStatus;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AgentModelRouter
{
	private static final int MAX_TOOL_CALLS = 8;

	private final RuneSlopConfig config;
	private final Consumer<Runnable> clientInvoker;
	private final LlmHttpClient httpClient;
	private final AgentSkillRegistry skills;
	private final SimulationEngine engine;
	private final Runnable stateChanged;
	private final AtomicInteger inFlight = new AtomicInteger();
	private final Map<UUID, String> pendingDirectRequests = new ConcurrentHashMap<>();
	private volatile boolean active;
	private volatile int generation;

	public AgentModelRouter(RuneSlopConfig config, Consumer<Runnable> clientInvoker, LlmHttpClient httpClient,
		AgentSkillRegistry skills, SimulationEngine engine, Runnable stateChanged)
	{
		this.config = config;
		this.clientInvoker = clientInvoker;
		this.httpClient = httpClient;
		this.skills = skills;
		this.engine = engine;
		this.stateChanged = stateChanged;
	}

	public void start()
	{
		generation++;
		active = true;
	}

	public void stop()
	{
		active = false;
		generation++;
		httpClient.cancelAll();
		inFlight.set(0);
		pendingDirectRequests.clear();
		for (SimAgent agent : engine.getAgents())
		{
			agent.setRoutineInFlight(false);
			agent.setSocialInFlight(false);
		}
	}

	public void requestRoutine(SimAgent agent)
	{
		if (!active || agent.isRoutineInFlight())
		{
			return;
		}
		ModelProvider provider = config.routineProvider();
		if (provider == ModelProvider.DISABLED || !reserve())
		{
			engine.addFallbackPlan(agent);
			return;
		}

		agent.setRoutineInFlight(true);
		submit(ModelLane.ROUTINE, provider, config.routineModel(), agent, null, null, false);
	}

	public void requestSocial(SimAgent agent, String sanitizedMessage, boolean directRequest)
	{
		if (!active)
		{
			return;
		}
		if (agent.isSocialInFlight())
		{
			if (directRequest)
			{
				// Latest-wins: a newer direct message supersedes an older queued one for the same agent.
				pendingDirectRequests.put(agent.getProfile().getId(), sanitizedMessage);
			}
			return;
		}
		ModelProvider provider = config.socialProvider();
		if (provider == ModelProvider.DISABLED || !reserve())
		{
			engine.addFallbackReply(agent, sanitizedMessage, directRequest);
			return;
		}

		agent.setSocialInFlight(true);
		submit(ModelLane.SOCIAL, provider, config.socialModel(), agent, sanitizedMessage, null, directRequest);
	}

	public SocialRequestStatus requestAmbientTurn(ConversationTurnRequest request)
	{
		SimAgent speaker = request.getSpeaker();
		if (!active)
		{
			return SocialRequestStatus.UNAVAILABLE;
		}
		if (speaker.isSocialInFlight())
		{
			return SocialRequestStatus.BUSY;
		}
		ModelProvider provider = config.socialProvider();
		if (provider == ModelProvider.DISABLED)
		{
			return SocialRequestStatus.UNAVAILABLE;
		}
		if (!reserve())
		{
			return SocialRequestStatus.BUSY;
		}
		speaker.setSocialInFlight(true);
		submit(ModelLane.SOCIAL, provider, config.socialModel(), speaker, null, request, false);
		return SocialRequestStatus.STARTED;
	}

	private boolean reserve()
	{
		while (true)
		{
			int current = inFlight.get();
			if (current >= config.maxConcurrentRequests())
			{
				return false;
			}
			if (inFlight.compareAndSet(current, current + 1))
			{
				return true;
			}
		}
	}

	private void submit(ModelLane lane, ModelProvider provider, String model, SimAgent agent,
		String playerMessage, ConversationTurnRequest conversationRequest, boolean directRequest)
	{
		final int requestGeneration = generation;
		// Live world context is local-only: never include it in third-party (OpenRouter) prompts.
		String worldContext = provider == ModelProvider.OLLAMA ? engine.getWorldSnapshot().summary() : "";
		httpClient.submit(provider, model, systemPrompt(lane, agent, conversationRequest, directRequest),
			userPrompt(lane, agent, playerMessage, worldContext, conversationRequest),
			skills.toolSchemas(lane, conversationRequest != null, directRequest), new LlmCallback()
			{
				@Override
				public void onSuccess(LlmResponse response)
				{
					if (generation == requestGeneration)
					{
						inFlight.updateAndGet(value -> Math.max(0, value - 1));
					}
					clientInvoker.accept(() ->
					{
						if (active && generation == requestGeneration)
						{
							apply(lane, agent, playerMessage, conversationRequest, directRequest, response);
						}
					});
				}

				@Override
				public void onFailure(String reason)
				{
					if (generation == requestGeneration)
					{
						inFlight.updateAndGet(value -> Math.max(0, value - 1));
					}
					clientInvoker.accept(() ->
					{
						if (active && generation == requestGeneration)
						{
							fail(lane, agent, playerMessage, conversationRequest, directRequest, reason);
						}
					});
				}
			});
	}

	private void apply(ModelLane lane, SimAgent agent, String playerMessage,
		ConversationTurnRequest conversationRequest, boolean directRequest, LlmResponse response)
	{
		if (!active || (conversationRequest != null
			&& !engine.isConversationActive(conversationRequest.getConversationId())))
		{
			agent.setSocialInFlight(false);
			drainPendingDirect(agent);
			return;
		}

		SkillContext context = conversationRequest == null
			? new SkillContext(engine, config.actionQueueLimit(), null, 0,
				lane == ModelLane.SOCIAL && directRequest)
			: new SkillContext(engine, config.actionQueueLimit(),
				conversationRequest.getRecipient().getProfile().getName(), conversationRequest.getConversationId());
		int accepted = 0;
		int count = 0;
		LlmToolCall speechCall = null;
		for (LlmToolCall call : response.getToolCalls())
		{
			if (++count > MAX_TOOL_CALLS)
			{
				break;
			}
			if (!toolAllowed(lane, conversationRequest, directRequest, call.getName()))
			{
				continue;
			}
			if ("speak".equalsIgnoreCase(call.getName()))
			{
				speechCall = call;
				continue;
			}
			if (skills.apply(call.getName(), agent, call.getArguments(), context).isAccepted())
			{
				accepted++;
			}
		}
		if (speechCall != null && skills.apply(speechCall.getName(), agent, speechCall.getArguments(), context).isAccepted())
		{
			accepted++;
		}

		if (lane == ModelLane.SOCIAL && conversationRequest != null && !context.isSpeechQueued())
		{
			String content = cleanDialogue(response.getContent(), agent.getProfile().getName(), 80);
			if (!content.isEmpty())
			{
				agent.enqueueConversationFirst(SimAction.conversationSpeak(content,
					conversationRequest.getRecipient().getProfile().getName(),
					conversationRequest.getConversationId()), config.actionQueueLimit());
				context.markSpeechQueued();
			}
		}
		else if (lane == ModelLane.SOCIAL && !context.isSpeechQueued())
		{
			String content = cleanDialogue(response.getContent(), agent.getProfile().getName(), 80);
			if (content.isEmpty() && directRequest && accepted > 0)
			{
				content = "sure";
			}
			if (!content.isEmpty())
			{
				agent.enqueueFirst(SimAction.speak(content, "player"), config.actionQueueLimit());
				context.markSpeechQueued();
				accepted++;
			}
		}

		if (lane == ModelLane.ROUTINE)
		{
			agent.setRoutineInFlight(false);
			if (accepted == 0)
			{
				engine.addFallbackPlan(agent);
			}
		}
		else
		{
			agent.setSocialInFlight(false);
			if (conversationRequest != null && !context.isSpeechQueued())
			{
				engine.conversationTurnSkipped(conversationRequest.getConversationId());
			}
			else if (conversationRequest == null && accepted == 0)
			{
				engine.addFallbackReply(agent, playerMessage, directRequest);
			}
		}
		stateChanged.run();
		drainPendingDirect(agent);
	}

	private void fail(ModelLane lane, SimAgent agent, String playerMessage,
		ConversationTurnRequest conversationRequest, boolean directRequest, String reason)
	{
		log.debug("RuneSlop {} request failed for {}: {}", lane, agent.getProfile().getName(), reason);
		if (!active)
		{
			return;
		}
		if (lane == ModelLane.ROUTINE)
		{
			agent.setRoutineInFlight(false);
			engine.addFallbackPlan(agent);
		}
		else
		{
			agent.setSocialInFlight(false);
			if (conversationRequest == null)
			{
				engine.addFallbackReply(agent, playerMessage, directRequest);
			}
			else
			{
				engine.conversationTurnFailed(conversationRequest.getConversationId());
			}
		}
		drainPendingDirect(agent);
	}

	private void drainPendingDirect(SimAgent agent)
	{
		if (!active || agent.isSocialInFlight())
		{
			return;
		}
		String pending = pendingDirectRequests.remove(agent.getProfile().getId());
		if (pending != null)
		{
			requestSocial(agent, pending, true);
		}
	}

	private static String systemPrompt(ModelLane lane, SimAgent agent, ConversationTurnRequest conversationRequest,
		boolean directRequest)
	{
		String shared = "You control only one fictional RuneScape-like puppet in a private local simulation. "
			+ "Never claim to affect the real game. Stay in character and use only supplied tools. Chat like a real OSRS public-chat player: "
			+ "one line under 80 characters, usually lowercase, concise and context-aware. Use slang or a typo only when natural. "
			+ "Avoid stage directions, polished speeches, repeated greetings or names, forced jokes, lore dumps, and meta-commentary. "
			+ "Never request credentials or personal information. Name: " + agent.getProfile().getName()
			+ ". Personality: " + agent.getProfile().getPersonality() + ". Goal: " + agent.getProfile().getGoal() + ". ";
		if (lane == ModelLane.ROUTINE)
		{
			return shared + "Queue a varied peaceful routine of 3 to 6 actions. Prefer bank_stand, woodcut, fish, idle, navigate, and occasional emote. "
				+ "Emote only when it fits the moment (e.g. a quick cheer after a good catch, a think while deciding) and keep it rare. "
				+ "Choose NET or ROD when fishing. Speak rarely.";
		}
		if (conversationRequest != null)
		{
			String instruction = conversationRequest.getLineNumber() == 1
				? "Start one casual line with " : "Write exactly one casual reply to ";
			return shared + instruction
				+ conversationRequest.getRecipient().getProfile().getName()
				+ ". Do not address them by name unless it is genuinely needed."
				+ (conversationRequest.getLineNumber() == 1 ? "" : " Respond directly to the latest line without another greeting.")
				+ " A fitting emote alongside your line is welcome when it feels natural, not every turn.";
		}
		if (directRequest)
		{
			return shared + "The player directly asked you to do something. Decide independently whether it fits your personality and current activity. "
				+ "To accept, call the relevant action tool and optionally speak. To refuse, speak briefly or do nothing. Always honor stop_following.";
		}
		return shared + "React briefly to the supplied social event. Decide whether to speak, emote, remember, act, or do nothing. "
			+ "When you emote, pick one that fits: wave back when greeted, laugh at a joke, nod yes or no to agree or disagree, "
			+ "shrug or think when unsure, cheer or clap for good news. Emote only when it fits the moment, not every time.";
	}

	private static String userPrompt(ModelLane lane, SimAgent agent, String playerMessage, String worldContext,
		ConversationTurnRequest conversationRequest)
	{
		String activity = agent.getCurrentAction() == null ? "none" : agent.getCurrentAction().getType().name();
		String state = "Synthetic state: location=" + agent.getLocation().name() + ", activity=" + activity
			+ ", queued_actions=" + agent.getQueueSize() + ", memory=" + agent.getRecord().getMemory().getFacts() + ".";
		String base;
		if (conversationRequest != null)
		{
			StringBuilder transcript = new StringBuilder();
			for (ConversationLine line : conversationRequest.getTranscript())
			{
				transcript.append(' ').append(line.getSpeaker()).append(": ").append(clean(line.getMessage(), 120));
			}
			base = state + " Conversation line " + conversationRequest.getLineNumber() + " of "
				+ conversationRequest.getMaxLines() + ". Transcript:" + transcript;
		}
		else
		{
			base = lane == ModelLane.ROUTINE ? state : state + " Social event: " + clean(playerMessage, 180);
		}
		if (worldContext != null && !worldContext.isEmpty())
		{
			base = base + " Live context: " + worldContext;
		}
		return base;
	}

	private static String clean(String value, int max)
	{
		String clean = value == null ? "" : value.replaceAll("<[^>]+>", "").replaceAll("[\\p{Cntrl}]", "").trim();
		return clean.length() <= max ? clean : clean.substring(0, max);
	}

	private static String cleanDialogue(String value, String agentName, int max)
	{
		String clean = clean(value, max * 2).replaceAll("\\s+", " ").trim();
		clean = clean.replaceFirst("(?i)^" + Pattern.quote(agentName) + "\\s*:\\s*", "");
		if (clean.length() >= 2 && ((clean.startsWith("\"") && clean.endsWith("\""))
			|| (clean.startsWith("'") && clean.endsWith("'"))))
		{
			clean = clean.substring(1, clean.length() - 1).trim();
		}
		return clean.length() <= max ? clean : clean.substring(0, max).trim();
	}

	private static boolean toolAllowed(ModelLane lane, ConversationTurnRequest conversationRequest,
		boolean directRequest, String name)
	{
		String normalized = name == null ? "" : name.toLowerCase(Locale.ROOT);
		if (conversationRequest != null)
		{
			return "speak".equals(normalized) || "remember".equals(normalized) || "emote".equals(normalized);
		}
		return directRequest || !("follow_player".equals(normalized) || "stop_following".equals(normalized));
	}
}
