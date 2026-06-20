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
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.client.callback.ClientThread;

public class AgentModelRouter
{
	private static final int MAX_TOOL_CALLS = 8;

	private final RuneSlopConfig config;
	private final ClientThread clientThread;
	private final LlmHttpClient httpClient;
	private final AgentSkillRegistry skills;
	private final SimulationEngine engine;
	private final Runnable stateChanged;
	private final AtomicInteger inFlight = new AtomicInteger();
	private volatile boolean active;
	private volatile int generation;

	public AgentModelRouter(RuneSlopConfig config, ClientThread clientThread, LlmHttpClient httpClient,
		AgentSkillRegistry skills, SimulationEngine engine, Runnable stateChanged)
	{
		this.config = config;
		this.clientThread = clientThread;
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
		submit(ModelLane.ROUTINE, provider, config.routineModel(), agent, null, null);
	}

	public void requestSocial(SimAgent agent, String sanitizedMessage)
	{
		if (!active || agent.isSocialInFlight())
		{
			return;
		}
		ModelProvider provider = config.socialProvider();
		if (provider == ModelProvider.DISABLED || !reserve())
		{
			engine.addFallbackReply(agent, sanitizedMessage);
			return;
		}

		agent.setSocialInFlight(true);
		submit(ModelLane.SOCIAL, provider, config.socialModel(), agent, sanitizedMessage, null);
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
		submit(ModelLane.SOCIAL, provider, config.socialModel(), speaker, null, request);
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
		String playerMessage, ConversationTurnRequest conversationRequest)
	{
		final int requestGeneration = generation;
		// Live world context is local-only: never include it in third-party (OpenRouter) prompts.
		String worldContext = provider == ModelProvider.OLLAMA ? engine.getWorldSnapshot().summary() : "";
		httpClient.submit(provider, model, systemPrompt(lane, agent, conversationRequest),
			userPrompt(lane, agent, playerMessage, worldContext, conversationRequest),
			skills.toolSchemas(), new LlmCallback()
			{
				@Override
				public void onSuccess(LlmResponse response)
				{
					if (generation == requestGeneration)
					{
						inFlight.updateAndGet(value -> Math.max(0, value - 1));
					}
					clientThread.invoke(() ->
					{
						if (active && generation == requestGeneration)
						{
							apply(lane, agent, playerMessage, conversationRequest, response);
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
					clientThread.invoke(() ->
					{
						if (active && generation == requestGeneration)
						{
							fail(lane, agent, playerMessage, conversationRequest);
						}
					});
				}
			});
	}

	private void apply(ModelLane lane, SimAgent agent, String playerMessage,
		ConversationTurnRequest conversationRequest, LlmResponse response)
	{
		if (!active || conversationRequest != null
			&& !engine.isConversationActive(conversationRequest.getConversationId()))
		{
			agent.setSocialInFlight(false);
			return;
		}

		SkillContext context = conversationRequest == null
			? new SkillContext(engine, config.actionQueueLimit())
			: new SkillContext(engine, config.actionQueueLimit(),
				conversationRequest.getRecipient().getProfile().getName(), conversationRequest.getConversationId());
		int accepted = 0;
		int count = 0;
		for (LlmToolCall call : response.getToolCalls())
		{
			if (++count > MAX_TOOL_CALLS)
			{
				break;
			}
			if (skills.apply(call.getName(), agent, call.getArguments(), context).isAccepted())
			{
				accepted++;
			}
		}

		if (lane == ModelLane.SOCIAL && conversationRequest != null && !context.isSpeechQueued())
		{
			String content = clean(response.getContent(), 120);
			if (!content.isEmpty())
			{
				agent.enqueueConversationFirst(SimAction.conversationSpeak(content,
					conversationRequest.getRecipient().getProfile().getName(),
					conversationRequest.getConversationId()), config.actionQueueLimit());
				context.markSpeechQueued();
			}
		}
		else if (lane == ModelLane.SOCIAL && accepted == 0)
		{
			String content = clean(response.getContent(), 120);
			if (!content.isEmpty())
			{
				agent.enqueueFirst(SimAction.speak(content, "player"), config.actionQueueLimit());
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
				engine.addFallbackReply(agent, playerMessage);
			}
		}
		stateChanged.run();
	}

	private void fail(ModelLane lane, SimAgent agent, String playerMessage,
		ConversationTurnRequest conversationRequest)
	{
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
				engine.addFallbackReply(agent, playerMessage);
			}
			else
			{
				engine.conversationTurnFailed(conversationRequest.getConversationId());
			}
		}
	}

	private static String systemPrompt(ModelLane lane, SimAgent agent, ConversationTurnRequest conversationRequest)
	{
		String shared = "You control only one fictional RuneScape-like puppet in a private local simulation. "
			+ "Never claim to affect the real game. Stay in character, use only the supplied tools, keep chat under 100 characters, "
			+ "and never request credentials or personal information. Name: " + agent.getProfile().getName()
			+ ". Personality: " + agent.getProfile().getPersonality() + ". Goal: " + agent.getProfile().getGoal() + ". ";
		if (lane == ModelLane.ROUTINE)
		{
			return shared + "Queue a varied peaceful routine of 3 to 6 actions. Prefer bank_stand, woodcut, fish, idle, navigate, and occasional emote. Do not speak unless it fits naturally.";
		}
		if (conversationRequest != null)
		{
			String instruction = conversationRequest.getLineNumber() == 1
				? "Start one casual line addressed to " : "Write exactly one casual reply to ";
			return shared + instruction
				+ conversationRequest.getRecipient().getProfile().getName()
				+ ". Keep it natural and varied; avoid stage directions and meta-commentary."
				+ (conversationRequest.getLineNumber() == 1 ? "" : " Respond directly to the latest line without another greeting.");
		}
		return shared + "React briefly to the supplied social event. Decide whether to speak, emote, remember, or do nothing.";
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
}
