package io.github.willthehuman.runeslop.agent;

import io.github.willthehuman.runeslop.ModelLane;
import io.github.willthehuman.runeslop.ModelProvider;
import io.github.willthehuman.runeslop.RuneSlopConfig;
import io.github.willthehuman.runeslop.llm.LlmCallback;
import io.github.willthehuman.runeslop.llm.LlmHttpClient;
import io.github.willthehuman.runeslop.llm.LlmResponse;
import io.github.willthehuman.runeslop.llm.LlmToolCall;
import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import io.github.willthehuman.runeslop.sim.SimulationEngine;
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
		submit(ModelLane.ROUTINE, provider, config.routineModel(), agent, null);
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
		submit(ModelLane.SOCIAL, provider, config.socialModel(), agent, sanitizedMessage);
	}

	public void requestAmbient(SimAgent speaker, SimAgent listener)
	{
		if (!active || speaker.isSocialInFlight())
		{
			return;
		}
		String event = "Synthetic neighbor " + listener.getProfile().getName()
			+ " is nearby. Start one brief in-character exchange addressed to them.";
		ModelProvider provider = config.socialProvider();
		if (provider == ModelProvider.DISABLED || !reserve())
		{
			engine.addFallbackAmbient(speaker, listener);
			return;
		}
		speaker.setSocialInFlight(true);
		submit(ModelLane.SOCIAL, provider, config.socialModel(), speaker, event);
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

	private void submit(ModelLane lane, ModelProvider provider, String model, SimAgent agent, String playerMessage)
	{
		final int requestGeneration = generation;
		httpClient.submit(provider, model, systemPrompt(lane, agent), userPrompt(lane, agent, playerMessage),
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
							apply(lane, agent, playerMessage, response);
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
							fail(lane, agent, playerMessage);
						}
					});
				}
			});
	}

	private void apply(ModelLane lane, SimAgent agent, String playerMessage, LlmResponse response)
	{
		if (!active)
		{
			return;
		}

		SkillContext context = new SkillContext(engine, config.actionQueueLimit());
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

		if (lane == ModelLane.SOCIAL && accepted == 0)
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
			if (accepted == 0)
			{
				engine.addFallbackReply(agent, playerMessage);
			}
		}
		stateChanged.run();
	}

	private void fail(ModelLane lane, SimAgent agent, String playerMessage)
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
			engine.addFallbackReply(agent, playerMessage);
		}
	}

	private static String systemPrompt(ModelLane lane, SimAgent agent)
	{
		String shared = "You control only one fictional RuneScape-like puppet in a private local simulation. "
			+ "Never claim to affect the real game. Stay in character, use only the supplied tools, keep chat under 100 characters, "
			+ "and never request credentials or personal information. Name: " + agent.getProfile().getName()
			+ ". Personality: " + agent.getProfile().getPersonality() + ". Goal: " + agent.getProfile().getGoal() + ". ";
		if (lane == ModelLane.ROUTINE)
		{
			return shared + "Queue a varied peaceful routine of 3 to 6 actions. Prefer bank_stand, woodcut, fish, idle, navigate, and occasional emote. Do not speak unless it fits naturally.";
		}
		return shared + "React briefly to the supplied social event. Decide whether to speak, emote, remember, or do nothing.";
	}

	private static String userPrompt(ModelLane lane, SimAgent agent, String playerMessage)
	{
		String activity = agent.getCurrentAction() == null ? "none" : agent.getCurrentAction().getType().name();
		String state = "Synthetic state: location=" + agent.getLocation().name() + ", activity=" + activity
			+ ", queued_actions=" + agent.getQueueSize() + ", memory=" + agent.getRecord().getMemory().getFacts() + ".";
		return lane == ModelLane.ROUTINE ? state : state + " Social event: " + clean(playerMessage, 180);
	}

	private static String clean(String value, int max)
	{
		String clean = value == null ? "" : value.replaceAll("<[^>]+>", "").replaceAll("[\\p{Cntrl}]", "").trim();
		return clean.length() <= max ? clean : clean.substring(0, max);
	}
}
