package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.IntSupplier;
import net.runelite.api.coords.WorldPoint;

public class SimulationEngine
{
	private final SimulationListener listener;
	private final IntSupplier queueLimit;
	private final IntSupplier planningMinutes;
	private final IntSupplier memoryLimit;
	private final List<SimAgent> agents = new ArrayList<>();
	private Random random;
	private CastState castState;
	private long tickCount;
	private long nextAmbientTick = 100;

	public SimulationEngine(SimulationListener listener, IntSupplier queueLimit,
		IntSupplier planningMinutes, IntSupplier memoryLimit, long seed)
	{
		this.listener = listener;
		this.queueLimit = queueLimit;
		this.planningMinutes = planningMinutes;
		this.memoryLimit = memoryLimit;
		this.random = new Random(seed);
	}

	public void load(CastState state, int population)
	{
		castState = state != null && state.isValid() ? state : CuratedCast.create();
		agents.clear();
		int count = Math.min(Math.max(1, population), castState.getAgents().size());
		for (int i = 0; i < count; i++)
		{
			SimAgent agent = new SimAgent(castState.getAgents().get(i));
			if (agent.getQueueSize() == 0)
			{
				addFallbackPlan(agent);
			}
			agents.add(agent);
		}
	}

	public List<SimAgent> getAgents()
	{
		return Collections.unmodifiableList(agents);
	}

	public CastState getCastState()
	{
		for (SimAgent agent : agents)
		{
			agent.getRecord().setLastLocation(agent.getLocation());
			agent.getRecord().setQueuedActions(agent.snapshotSchedule());
		}
		return castState;
	}

	public void tick()
	{
		for (SimAgent agent : agents)
		{
			if (agent.getCurrentAction() == null && agent.getQueueSize() == 0)
			{
				addFallbackPlan(agent);
			}

			agent.tick();
			SimAction started = agent.consumeStartedAction();
			if (started != null && started.getType() == ActivityType.SPEAK)
			{
				agent.showSpeech(started.getText());
				if (started.getTarget() != null && !started.getTarget().trim().isEmpty())
				{
					agent.getRecord().getRelationships().merge(started.getTarget(), 1, Integer::sum);
				}
				listener.onSpeech(agent, started.getText());
			}

			if (agent.getQueueSize() <= 1 && !agent.isRoutineInFlight())
			{
				listener.onRoutineNeeded(agent);
			}
		}
		tickCount++;
		if (agents.size() > 1 && tickCount >= nextAmbientTick)
		{
			requestAmbientConversation();
			nextAmbientTick = tickCount + 80 + random.nextInt(121);
		}
	}

	private void requestAmbientConversation()
	{
		SimAgent speaker = agents.get(random.nextInt(agents.size()));
		if (speaker.isSocialInFlight())
		{
			return;
		}
		List<SimAgent> others = new ArrayList<>(agents);
		others.remove(speaker);
		others.sort(Comparator.comparingInt(other -> other.getPosition().distanceTo2D(speaker.getPosition())));
		listener.onAmbientSocialNeeded(speaker, others.get(0));
	}

	public void handleLocalChat(String message, WorldPoint player, int radius, double chanceMultiplier,
		long cooldownMillis, long now)
	{
		String sanitized = sanitizeChat(message);
		if (sanitized.isEmpty() || player == null)
		{
			return;
		}

		List<ScoredAgent> eligible = new ArrayList<>();
		String lower = sanitized.toLowerCase(Locale.ROOT);
		for (SimAgent agent : agents)
		{
			if (agent.isSocialInFlight() || now - agent.getLastSocialAt() < cooldownMillis)
			{
				continue;
			}

			int distance = agent.getPosition().distanceTo2D(player);
			if (distance > radius)
			{
				continue;
			}

			double mention = lower.contains(agent.getProfile().getName().toLowerCase(Locale.ROOT)) ? .65 : 0;
			double distanceWeight = 1.0 - (distance / (double) Math.max(1, radius));
			double score = agent.getProfile().getResponseChance() * chanceMultiplier
				+ agent.getProfile().getSociability() * .25 + distanceWeight * .20 + mention;
			double roll = deterministicRoll(agent, sanitized, now);
			if (roll < Math.min(.98, score))
			{
				eligible.add(new ScoredAgent(agent, score - roll));
			}
		}

		eligible.sort(Comparator.comparingDouble(ScoredAgent::getScore).reversed());
		int respondents = Math.min(eligible.size(), eligible.size() > 1 && random.nextDouble() < .18 ? 2 : 1);
		for (int i = 0; i < respondents; i++)
		{
			SimAgent agent = eligible.get(i).agent;
			agent.setLastSocialAt(now);
			listener.onSocialNeeded(agent, sanitized);
		}
	}

	public void addFallbackReply(SimAgent agent, String message)
	{
		String lower = message.toLowerCase(Locale.ROOT);
		String reply;
		if (lower.contains("hi") || lower.contains("hello") || lower.contains("hey"))
		{
			String[] greetings = {"hey", "yo", "hello there", "sup"};
			reply = greetings[Math.floorMod(agent.getProfile().getName().hashCode(), greetings.length)];
		}
		else
		{
			reply = "fair enough";
		}
		agent.enqueueFirst(SimAction.speak(reply, "player"), queueLimit.getAsInt());
	}

	public void addFallbackAmbient(SimAgent speaker, SimAgent listener)
	{
		String[] lines = {
			listener.getProfile().getName() + ", busy day?",
			"reckon the willows know we're here?",
			"bank standing is a skill, actually",
			listener.getProfile().getName() + ", any luck?"
		};
		int index = Math.floorMod(speaker.getProfile().getName().hashCode() + (int) tickCount, lines.length);
		speaker.enqueueFirst(SimAction.speak(lines[index], listener.getProfile().getName()), queueLimit.getAsInt());
	}

	public void remember(SimAgent agent, String fact)
	{
		agent.getRecord().getMemory().addFact(fact, memoryLimit.getAsInt());
	}

	public void addFallbackPlan(SimAgent agent)
	{
		int targetTicks = Math.max(300, planningMinutes.getAsInt() * 100);
		int planned = 0;
		while (planned < targetTicks && agent.getQueueSize() < queueLimit.getAsInt() - 1)
		{
			ActivityType activity = chooseActivity(agent);
			DraynorLocation location = chooseLocation(activity);
			if (agent.getLocation() != location)
			{
				agent.enqueue(SimAction.navigate(location), queueLimit.getAsInt());
			}
			int duration = 35 + random.nextInt(86);
			agent.enqueue(SimAction.activity(activity, location, duration), queueLimit.getAsInt());
			planned += duration;
		}
	}

	private ActivityType chooseActivity(SimAgent agent)
	{
		double value = random.nextDouble() + agent.getProfile().getCuriosity() * .15;
		if (value < .28)
		{
			return ActivityType.BANK_STAND;
		}
		if (value < .58)
		{
			return ActivityType.WOODCUT;
		}
		if (value < .88)
		{
			return ActivityType.FISH;
		}
		return ActivityType.IDLE;
	}

	private DraynorLocation chooseLocation(ActivityType activity)
	{
		switch (activity)
		{
			case BANK_STAND:
				return random.nextBoolean() ? DraynorLocation.BANK_NORTH : DraynorLocation.BANK_SOUTH;
			case WOODCUT:
				return random.nextBoolean() ? DraynorLocation.WILLOW_NORTH : DraynorLocation.WILLOW_SOUTH;
			case FISH:
				return random.nextBoolean() ? DraynorLocation.FISHING_NORTH : DraynorLocation.FISHING_SOUTH;
			default:
				return random.nextBoolean() ? DraynorLocation.VILLAGE_SQUARE : DraynorLocation.MARKET;
		}
	}

	private static double deterministicRoll(SimAgent agent, String message, long now)
	{
		long seed = agent.getProfile().getId().getMostSignificantBits() ^ message.hashCode() ^ (now / 5_000L);
		return new Random(seed).nextDouble();
	}

	public static String sanitizeChat(String message)
	{
		if (message == null)
		{
			return "";
		}
		String plain = message.replaceAll("<[^>]+>", "").replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "").trim();
		return plain.length() <= 180 ? plain : plain.substring(0, 180);
	}

	private static final class ScoredAgent
	{
		private final SimAgent agent;
		private final double score;

		private ScoredAgent(SimAgent agent, double score)
		{
			this.agent = agent;
			this.score = score;
		}

		private double getScore()
		{
			return score;
		}
	}
}
