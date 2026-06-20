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
	private final IntSupplier socialRadius;
	private final IntSupplier socialCooldownSeconds;
	private final IntSupplier ambientConversationLines;
	private final List<SimAgent> agents = new ArrayList<>();
	private Random random;
	private CastState castState;
	private Pathfinder pathfinder;
	private ResourceLocator resourceLocator;
	private volatile WorldSnapshot worldSnapshot = WorldSnapshot.empty();
	private long tickCount;
	private long nextAmbientTick = 100;
	private long nextConversationId = 1;
	private ConversationSession conversation;

	public SimulationEngine(SimulationListener listener, IntSupplier queueLimit,
		IntSupplier planningMinutes, IntSupplier memoryLimit, long seed)
	{
		this(listener, queueLimit, planningMinutes, memoryLimit, () -> 12, () -> 10, () -> 3, seed);
	}

	public SimulationEngine(SimulationListener listener, IntSupplier queueLimit,
		IntSupplier planningMinutes, IntSupplier memoryLimit, IntSupplier socialRadius,
		IntSupplier socialCooldownSeconds, IntSupplier ambientConversationLines, long seed)
	{
		this.listener = listener;
		this.queueLimit = queueLimit;
		this.planningMinutes = planningMinutes;
		this.memoryLimit = memoryLimit;
		this.socialRadius = socialRadius;
		this.socialCooldownSeconds = socialCooldownSeconds;
		this.ambientConversationLines = ambientConversationLines;
		this.random = new Random(seed);
	}

	public void load(CastState state, int population)
	{
		cancelConversation();
		castState = state != null && state.isValid() ? state : CuratedCast.create();
		agents.clear();
		int count = Math.min(Math.max(1, population), castState.getAgents().size());
		for (int i = 0; i < count; i++)
		{
			SimAgent agent = new SimAgent(castState.getAgents().get(i));
			agent.setPathfinder(pathfinder);
			agent.setResourceLocator(resourceLocator);
			if (agent.getQueueSize() == 0)
			{
				addFallbackPlan(agent);
			}
			agents.add(agent);
		}
	}

	public void setResourceLocator(ResourceLocator resourceLocator)
	{
		this.resourceLocator = resourceLocator;
		for (SimAgent agent : agents)
		{
			agent.setResourceLocator(resourceLocator);
		}
	}

	public void setPathfinder(Pathfinder pathfinder)
	{
		this.pathfinder = pathfinder;
		for (SimAgent agent : agents)
		{
			agent.setPathfinder(pathfinder);
		}
	}

	public void setWorldSnapshot(WorldSnapshot worldSnapshot)
	{
		this.worldSnapshot = worldSnapshot == null ? WorldSnapshot.empty() : worldSnapshot;
	}

	public WorldSnapshot getWorldSnapshot()
	{
		return worldSnapshot;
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
				handleConversationSpeech(agent, started);
			}

			if (agent.getQueueSize() <= 1 && !agent.isRoutineInFlight())
			{
				listener.onRoutineNeeded(agent);
			}
		}
		tickCount++;
		advanceConversation();
		if (agents.size() > 1 && tickCount >= nextAmbientTick)
		{
			requestAmbientConversation();
			nextAmbientTick = tickCount + 80 + random.nextInt(121);
		}
	}

	void requestAmbientConversation()
	{
		if (conversation != null || agents.size() < 2)
		{
			return;
		}
		long now = System.currentTimeMillis();
		long cooldown = Math.max(0, socialCooldownSeconds.getAsInt()) * 1_000L;
		List<AgentPair> pairs = new ArrayList<>();
		for (int i = 0; i < agents.size(); i++)
		{
			SimAgent first = agents.get(i);
			if (!sociallyAvailable(first, now, cooldown))
			{
				continue;
			}
			for (int j = i + 1; j < agents.size(); j++)
			{
				SimAgent second = agents.get(j);
				int distance = first.getPosition().distanceTo2D(second.getPosition());
				if (distance <= socialRadius.getAsInt() && sociallyAvailable(second, now, cooldown))
				{
					pairs.add(new AgentPair(first, second, distance));
				}
			}
		}
		if (pairs.isEmpty())
		{
			return;
		}
		pairs.sort(Comparator.comparingInt(AgentPair::getDistance));
		int nearestCount = Math.min(3, pairs.size());
		AgentPair pair = pairs.get(random.nextInt(nearestCount));
		SimAgent speaker = random.nextBoolean() ? pair.first : pair.second;
		SimAgent recipient = speaker == pair.first ? pair.second : pair.first;
		conversation = new ConversationSession(nextConversationId++, speaker, recipient,
			Math.max(1, Math.min(4, ambientConversationLines.getAsInt())), tickCount);
		advanceConversation();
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
			if (agent.isSocialInFlight() || isConversationParticipant(agent)
				|| now - agent.getLastSocialAt() < cooldownMillis)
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

	public void conversationTurnFailed(long conversationId)
	{
		if (conversation == null || conversation.id != conversationId)
		{
			return;
		}
		if (conversation.lines.isEmpty())
		{
			addFallbackAmbient(conversation.speaker, conversation.recipient);
		}
		cancelConversation();
	}

	public void conversationTurnSkipped(long conversationId)
	{
		if (conversation != null && conversation.id == conversationId)
		{
			cancelConversation();
		}
	}

	public boolean isConversationActive(long conversationId)
	{
		return conversation != null && conversation.id == conversationId;
	}

	public void cancelConversation()
	{
		if (conversation == null)
		{
			return;
		}
		long id = conversation.id;
		for (SimAgent agent : agents)
		{
			agent.cancelConversationActions(id);
		}
		conversation = null;
	}

	private void advanceConversation()
	{
		if (conversation == null || conversation.requestInFlight || tickCount < conversation.replyDueTick)
		{
			return;
		}
		if (conversation.speaker.getPosition().distanceTo2D(conversation.recipient.getPosition())
			> socialRadius.getAsInt())
		{
			cancelConversation();
			return;
		}
		ConversationTurnRequest request = new ConversationTurnRequest(conversation.id,
			conversation.speaker, conversation.recipient, conversation.lines,
			conversation.lines.size() + 1, conversation.maxLines);
		SocialRequestStatus status = listener.onAmbientTurnNeeded(request);
		if (status == SocialRequestStatus.STARTED)
		{
			conversation.requestInFlight = true;
			return;
		}
		if (status == SocialRequestStatus.UNAVAILABLE || tickCount >= conversation.requestDeadlineTick)
		{
			conversationTurnFailed(conversation.id);
		}
	}

	private void handleConversationSpeech(SimAgent agent, SimAction action)
	{
		if (!action.isConversationAction() || conversation == null
			|| action.getConversationId() != conversation.id)
		{
			return;
		}
		if (agent != conversation.speaker)
		{
			cancelConversation();
			return;
		}
		conversation.lines.add(new ConversationLine(agent.getProfile().getName(), action.getText()));
		long now = System.currentTimeMillis();
		agent.setLastSocialAt(now);
		conversation.recipient.setLastSocialAt(now);
		conversation.requestInFlight = false;
		if (conversation.lines.size() >= conversation.maxLines)
		{
			cancelConversation();
			return;
		}
		SimAgent previousSpeaker = conversation.speaker;
		conversation.speaker = conversation.recipient;
		conversation.recipient = previousSpeaker;
		conversation.replyDueTick = tickCount + 4 + random.nextInt(2);
		conversation.requestDeadlineTick = conversation.replyDueTick + 10;
	}

	private boolean isConversationParticipant(SimAgent agent)
	{
		return conversation != null && (conversation.speaker == agent || conversation.recipient == agent);
	}

	private static boolean sociallyAvailable(SimAgent agent, long now, long cooldown)
	{
		return !agent.isSocialInFlight() && now - agent.getLastSocialAt() >= cooldown;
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

	private static final class AgentPair
	{
		private final SimAgent first;
		private final SimAgent second;
		private final int distance;

		private AgentPair(SimAgent first, SimAgent second, int distance)
		{
			this.first = first;
			this.second = second;
			this.distance = distance;
		}

		private int getDistance()
		{
			return distance;
		}
	}

	private static final class ConversationSession
	{
		private final long id;
		private final int maxLines;
		private final List<ConversationLine> lines = new ArrayList<>();
		private SimAgent speaker;
		private SimAgent recipient;
		private long replyDueTick;
		private long requestDeadlineTick;
		private boolean requestInFlight;

		private ConversationSession(long id, SimAgent speaker, SimAgent recipient, int maxLines, long nowTick)
		{
			this.id = id;
			this.speaker = speaker;
			this.recipient = recipient;
			this.maxLines = maxLines;
			this.replyDueTick = nowTick;
			this.requestDeadlineTick = nowTick + 10;
		}
	}
}
