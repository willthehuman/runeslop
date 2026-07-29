package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import net.runelite.api.coords.WorldPoint;

public class SimulationEngine
{
	private static final long IN_FLIGHT_TIMEOUT_TICKS = 400;
	private static final Pattern GREETING = Pattern.compile("\\b(hi|hello|hey|yo|hiya|sup)\\b");
	private static final Pattern STOP_COMMAND = Pattern.compile("\\b(stop following|stop follow|stop it|quit following|"
		+ "don't follow|dont follow|leave me alone|go back|go do your own thing|do your own thing|you can stop)\\b");
	private static final Pattern FOLLOW_COMMAND = Pattern.compile("\\b(follow me|come with me|come along)\\b");
	private static final Pattern FISH_COMMAND = Pattern.compile("\\b(go fish|start fishing|do some fishing|fish with me)\\b");
	private static final Pattern WOODCUT_COMMAND = Pattern.compile("\\b(go woodcut|start woodcutting|"
		+ "chop (a |the )?(tree|willow)|cut (a |the )?(tree|willow))\\b");
	private static final Pattern BANK_COMMAND = Pattern.compile("\\b(bank stand|go to the bank|go bank)\\b");
	private static final Pattern IDLE_COMMAND = Pattern.compile("\\b(wait here|stay here|go idle|do nothing)\\b");
	private static final Pattern EMOTE_COMMAND = Pattern.compile("\\b(wave|dance|do an emote)\\b");
	private static final Pattern GENERAL_COMMAND = Pattern.compile("\\b(do something|choose something to do|go somewhere)\\b");

	private final SimulationListener listener;
	private final IntSupplier queueLimit;
	private final IntSupplier planningMinutes;
	private final IntSupplier memoryLimit;
	private final IntSupplier socialRadius;
	private final IntSupplier socialCooldownSeconds;
	private final IntSupplier ambientConversationLines;
	private final LongSupplier clock;
	private final List<SimAgent> agents = new ArrayList<>();
	private Random random;
	private CastState castState;
	private Pathfinder pathfinder;
	private ResourceLocator resourceLocator;
	private volatile WorldSnapshot worldSnapshot = WorldSnapshot.empty();
	private WorldPoint localPlayerPosition;
	private long tickCount;
	private long nextAmbientTick = 100;
	private long nextConversationId = 1;
	private ConversationSession conversation;

	public SimulationEngine(SimulationListener listener, IntSupplier queueLimit,
		IntSupplier planningMinutes, IntSupplier memoryLimit, long seed)
	{
		this(listener, queueLimit, planningMinutes, memoryLimit, () -> 12, () -> 10, () -> 3, System::currentTimeMillis, seed);
	}

	public SimulationEngine(SimulationListener listener, IntSupplier queueLimit,
		IntSupplier planningMinutes, IntSupplier memoryLimit, IntSupplier socialRadius,
		IntSupplier socialCooldownSeconds, IntSupplier ambientConversationLines, LongSupplier clock, long seed)
	{
		this.listener = listener;
		this.queueLimit = queueLimit;
		this.planningMinutes = planningMinutes;
		this.memoryLimit = memoryLimit;
		this.socialRadius = socialRadius;
		this.socialCooldownSeconds = socialCooldownSeconds;
		this.ambientConversationLines = ambientConversationLines;
		this.clock = clock;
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
			agent.setPlacementIndex(i);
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

	public void setLocalPlayerPosition(WorldPoint localPlayerPosition)
	{
		this.localPlayerPosition = localPlayerPosition;
	}

	public List<SimAgent> getAgents()
	{
		return new ArrayList<>(agents);
	}

	public CastState getCastState()
	{
		for (SimAgent agent : agents)
		{
			agent.getRecord().setLastLocation(agent.getLocation());
			agent.getRecord().setLastPosition(agent.getPosition());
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

			agent.tick(localPlayerPosition);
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
		long now = clock.getAsLong();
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
					pairs.add(new AgentPair(first, second, conversationRank(first, second, distance)));
				}
			}
		}
		if (pairs.isEmpty())
		{
			return;
		}
		pairs.sort(Comparator.comparingInt(AgentPair::getRank));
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

		String lower = sanitized.toLowerCase(Locale.ROOT);
		CommandType command = commandType(lower);
		if (command != CommandType.NONE)
		{
			boolean routed = false;
			for (SimAgent agent : agents)
			{
				boolean named = mentionsAgent(lower, agent) && agent.getPosition().distanceTo2D(player) <= radius;
				// A stop targets every puppet currently following the player, even if unnamed: a
				// following puppet stays within ~2 tiles, so it is always within social range.
				boolean stopTarget = command == CommandType.STOP_FOLLOWING && agent.isFollowing();
				if (!named && !stopTarget)
				{
					continue;
				}
				routed = true;
				if (isConversationParticipant(agent))
				{
					cancelConversation();
				}
				agent.setLastSocialAt(now);
				if (command == CommandType.STOP_FOLLOWING)
				{
					// Stop deterministically and acknowledge in-character. Never route a stop to the
					// social model, which would otherwise have follow_player available and could
					// immediately re-follow the puppet we were just told to release.
					agent.stopFollowing();
					acknowledgeStop(agent);
					continue;
				}
				listener.onSocialNeeded(agent, sanitized, true);
			}
			if (routed)
			{
				return;
			}
		}

		List<ScoredAgent> eligible = new ArrayList<>();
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
			listener.onSocialNeeded(agent, sanitized, false);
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
		if (conversation == null)
		{
			return;
		}
		if (conversation.requestInFlight)
		{
			if (tickCount >= conversation.requestDeadlineTick + IN_FLIGHT_TIMEOUT_TICKS)
			{
				conversationTurnFailed(conversation.id);
			}
			return;
		}
		if (tickCount < conversation.replyDueTick)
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
		long now = clock.getAsLong();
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
		addFallbackReply(agent, message, false);
	}

	public void addFallbackReply(SimAgent agent, String message, boolean directRequest)
	{
		String lower = message.toLowerCase(Locale.ROOT);
		CommandType command = directRequest ? commandType(lower) : CommandType.NONE;
		if (command != CommandType.NONE)
		{
			applyFallbackCommand(agent, message, command);
			return;
		}
		String reply;
		if (GREETING.matcher(lower).find())
		{
			String[] greetings = {"hey", "yo", "hiya", "sup"};
			reply = greetings[Math.floorMod(agent.getProfile().getName().hashCode(), greetings.length)];
		}
		else
		{
			String[] neutral = {"fair", "true tbh", "yeah fair", "lol"};
			reply = neutral[Math.floorMod(agent.getProfile().getName().hashCode() + message.hashCode(), neutral.length)];
		}
		agent.enqueueFirst(SimAction.speak(reply, "player"), queueLimit.getAsInt());
	}

	private void acknowledgeStop(SimAgent agent)
	{
		String[] acknowledgements = {"ok", "alright", "sure", "np"};
		String reply = acknowledgements[Math.floorMod(agent.getProfile().getName().hashCode(), acknowledgements.length)];
		agent.enqueueFirst(SimAction.speak(reply, "player"), queueLimit.getAsInt());
	}

	private void applyFallbackCommand(SimAgent agent, String message, CommandType command)
	{
		if (command == CommandType.STOP_FOLLOWING)
		{
			agent.stopFollowing();
			agent.enqueueFirst(SimAction.speak("ok", "player"), queueLimit.getAsInt());
			return;
		}

		if (!acceptsCommand(agent, message, command))
		{
			String[] refusals = {"nah im good", "maybe later", "busy rn", "not feeling it"};
			String refusal = refusals[Math.floorMod(agent.getProfile().getName().hashCode() + message.hashCode(), refusals.length)];
			agent.enqueueFirst(SimAction.speak(refusal, "player"), queueLimit.getAsInt());
			return;
		}

		switch (command)
		{
			case FOLLOW:
				agent.enqueueFirst(SimAction.follow(200), queueLimit.getAsInt());
				break;
			case FISH:
				queueFallbackActivity(agent, ActivityType.FISH, nearestLocation(agent, ActivityType.FISH));
				break;
			case WOODCUT:
				queueFallbackActivity(agent, ActivityType.WOODCUT, nearestLocation(agent, ActivityType.WOODCUT));
				break;
			case BANK_STAND:
				queueFallbackActivity(agent, ActivityType.BANK_STAND, nearestLocation(agent, ActivityType.BANK_STAND));
				break;
			case IDLE:
				agent.enqueueFirst(SimAction.activity(ActivityType.IDLE, agent.getLocation(), 50), queueLimit.getAsInt());
				break;
			case EMOTE:
				agent.enqueueFirst(SimAction.emote("WAVE"), queueLimit.getAsInt());
				break;
			case GENERAL:
				ActivityType[] choices = {ActivityType.FISH, ActivityType.WOODCUT, ActivityType.BANK_STAND, ActivityType.IDLE};
				ActivityType choice = choices[Math.floorMod(agent.getProfile().getName().hashCode() + message.hashCode(), choices.length)];
				if (choice == ActivityType.IDLE)
				{
					agent.enqueueFirst(SimAction.activity(ActivityType.IDLE, agent.getLocation(), 50), queueLimit.getAsInt());
				}
				else
				{
					queueFallbackActivity(agent, choice, nearestLocation(agent, choice));
				}
				break;
			default:
				break;
		}
		String[] acknowledgements = {"sure", "alright", "ye ok", "omw"};
		String reply = acknowledgements[Math.floorMod(agent.getProfile().getName().hashCode(), acknowledgements.length)];
		agent.enqueueFirst(SimAction.speak(reply, "player"), queueLimit.getAsInt());
	}

	private void queueFallbackActivity(SimAgent agent, ActivityType activity, DraynorLocation destination)
	{
		SimAction action = activity == ActivityType.FISH
			? SimAction.fish(destination, 100,
				(agent.getProfile().getId().getLeastSignificantBits() & 1L) == 0 ? FishingMethod.NET : FishingMethod.ROD)
			: SimAction.activity(activity, destination, 100);
		agent.enqueueFirst(action, queueLimit.getAsInt());
		if (agent.getLocation() != destination)
		{
			agent.enqueueFirst(SimAction.navigate(destination), queueLimit.getAsInt());
		}
	}

	private DraynorLocation nearestLocation(SimAgent agent, ActivityType activity)
	{
		DraynorLocation best = null;
		int bestDistance = Integer.MAX_VALUE;
		for (DraynorLocation location : DraynorLocation.values())
		{
			if (!location.supports(activity) || location.resourceActivity() != activity)
			{
				continue;
			}
			int distance = agent.getPosition().distanceTo2D(location.getPoint());
			if (distance < bestDistance)
			{
				best = location;
				bestDistance = distance;
			}
		}
		return best == null ? agent.getLocation() : best;
	}

	private static boolean acceptsCommand(SimAgent agent, String message, CommandType command)
	{
		double relationship = Math.min(.15,
			agent.getRecord().getRelationships().getOrDefault("player", 0) * .015);
		double chance = .18 + agent.getProfile().getSociability() * .28
			+ agent.getProfile().getCuriosity() * .22 + agent.getProfile().getPatience() * .12 + relationship;
		if (command == CommandType.FOLLOW)
		{
			chance += agent.getProfile().getSociability() * .08;
		}
		long seed = agent.getProfile().getId().getMostSignificantBits()
			^ agent.getProfile().getId().getLeastSignificantBits() ^ message.toLowerCase(Locale.ROOT).hashCode();
		return new Random(seed).nextDouble() < Math.min(.92, chance);
	}

	private static boolean mentionsAgent(String lowerMessage, SimAgent agent)
	{
		return agent.getNamePattern().matcher(lowerMessage).find();
	}

	private static CommandType commandType(String lowerMessage)
	{
		if (STOP_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.STOP_FOLLOWING;
		}
		if (FOLLOW_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.FOLLOW;
		}
		if (FISH_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.FISH;
		}
		if (WOODCUT_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.WOODCUT;
		}
		if (BANK_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.BANK_STAND;
		}
		if (IDLE_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.IDLE;
		}
		if (EMOTE_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.EMOTE;
		}
		if (GENERAL_COMMAND.matcher(lowerMessage).find())
		{
			return CommandType.GENERAL;
		}
		return CommandType.NONE;
	}

	public void addFallbackAmbient(SimAgent speaker, SimAgent listener)
	{
		ActivityType activity = speaker.getCurrentAction() == null ? ActivityType.IDLE
			: speaker.getCurrentAction().getType();
		String[] lines = activity == ActivityType.FISH
			? new String[]{"any luck?", "just shrimp again", "this spot's slow", "got any bait?"}
			: activity == ActivityType.WOODCUT
				? new String[]{"willows are packed", "wc lvl?", "this tree's taking ages", "nice axe"}
				: activity == ActivityType.BANK_STAND
					? new String[]{"just bankstanding?", "what are you training", "busy world today", "afk?"}
					: new String[]{"you questing?", "what you up to", "nice day for draynor", "sup"};
		int index = Math.floorMod(speaker.getProfile().getName().hashCode() + (int) tickCount, lines.length);
		speaker.enqueueFirst(SimAction.speak(lines[index], listener.getProfile().getName()), queueLimit.getAsInt());
	}

	private static int conversationRank(SimAgent first, SimAgent second, int distance)
	{
		int rank = distance * 10;
		if (first.getLocation() == second.getLocation())
		{
			rank -= 18;
		}
		ActivityType firstActivity = first.getCurrentAction() == null ? null : first.getCurrentAction().getType();
		ActivityType secondActivity = second.getCurrentAction() == null ? null : second.getCurrentAction().getType();
		if (firstActivity != null && firstActivity == secondActivity)
		{
			rank -= 8;
		}
		rank -= Math.min(10, first.getRecord().getRelationships()
			.getOrDefault(second.getProfile().getName(), 0));
		return rank;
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
			SimAction action = activity == ActivityType.FISH
				? SimAction.fish(location, duration, random.nextBoolean() ? FishingMethod.NET : FishingMethod.ROD)
				: SimAction.activity(activity, location, duration);
			agent.enqueue(action, queueLimit.getAsInt());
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
		private final int rank;

		private AgentPair(SimAgent first, SimAgent second, int rank)
		{
			this.first = first;
			this.second = second;
			this.rank = rank;
		}

		private int getRank()
		{
			return rank;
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

	private enum CommandType
	{
		NONE,
		FOLLOW,
		STOP_FOLLOWING,
		FISH,
		WOODCUT,
		BANK_STAND,
		IDLE,
		EMOTE,
		GENERAL
	}
}
