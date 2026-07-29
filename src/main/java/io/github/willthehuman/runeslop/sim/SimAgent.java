package io.github.willthehuman.runeslop.sim;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.coords.WorldPoint;

@Slf4j
public class SimAgent
{
	private static final int FOLLOW_DISTANCE = 2;
	private static final int FOLLOW_MAX_DISTANCE = 16;
	private static final int FOLLOW_MAX_FAILURES = 3;

	private final AgentRecord record;
	private final Deque<SimAction> queue = new ArrayDeque<>();
	private final Deque<WorldPoint> movement = new ArrayDeque<>();
	private Pathfinder pathfinder;
	private ResourceLocator resourceLocator;
	private DraynorLocation location;
	private WorldPoint previousPosition;
	private WorldPoint position;
	private SimAction currentAction;
	private SimAction startedAction;
	private int remainingTicks;
	private String overheadText;
	private int overheadTicks;
	private long lastSocialAt;
	private volatile boolean routineInFlight;
	private volatile boolean socialInFlight;
	private WorldPoint activityFacing;
	private WorldPoint navigationTarget;
	private boolean navigationExact;
	private WorldPoint lastFollowTarget;
	private int followFailures;
	private int placementIndex;
	private boolean spawnReconciled;
	private Pattern namePattern;

	public SimAgent(AgentRecord record)
	{
		this.record = record;
		this.location = record.getLastLocation() == null ? record.getHome() : record.getLastLocation();
		this.position = record.getLastPosition() == null ? location.getPoint() : record.getLastPosition();
		this.previousPosition = position;
		if (record.getQueuedActions() != null)
		{
			queue.addAll(record.getQueuedActions());
		}
	}

	public void setPathfinder(Pathfinder pathfinder)
	{
		this.pathfinder = pathfinder;
	}

	public void setResourceLocator(ResourceLocator resourceLocator)
	{
		this.resourceLocator = resourceLocator;
	}

	public void setPlacementIndex(int placementIndex)
	{
		this.placementIndex = Math.max(0, placementIndex);
	}

	public AgentRecord getRecord()
	{
		return record;
	}

	public AgentProfile getProfile()
	{
		return record.getProfile();
	}

	public Pattern getNamePattern()
	{
		if (namePattern == null)
		{
			String name = getProfile().getName().toLowerCase(Locale.ROOT);
			namePattern = Pattern.compile("(?<![a-z0-9_])" + Pattern.quote(name) + "(?![a-z0-9_])");
		}
		return namePattern;
	}

	public DraynorLocation getLocation()
	{
		return location;
	}

	public WorldPoint getPosition()
	{
		return position;
	}

	public WorldPoint getPreviousPosition()
	{
		return previousPosition;
	}

	public WorldPoint getActivityFacing()
	{
		return activityFacing;
	}

	public SimAction getCurrentAction()
	{
		return currentAction;
	}

	public int getQueueSize()
	{
		return queue.size();
	}

	public boolean enqueue(SimAction action, int limit)
	{
		if (action != null && queue.size() < limit)
		{
			queue.addLast(action);
			return true;
		}
		return false;
	}

	public void enqueueFirst(SimAction action, int limit)
	{
		if (action != null)
		{
			if (currentAction != null && currentAction.isInterruptible())
			{
				while (queue.size() >= Math.max(1, limit - 1))
				{
					queue.removeLast();
				}
				queue.addFirst(currentAction);
				currentAction = null;
				remainingTicks = 0;
				movement.clear();
			}
			while (queue.size() >= Math.max(1, limit))
			{
				queue.removeLast();
			}
			queue.addFirst(action);
		}
	}

	public void enqueueConversationFirst(SimAction action, int limit)
	{
		if (action == null || !action.isConversationAction())
		{
			return;
		}
		if (currentAction != null && currentAction.getType() == ActivityType.NAVIGATE)
		{
			while (queue.size() >= Math.max(1, limit - 1))
			{
				queue.removeLast();
			}
			queue.addFirst(currentAction);
			currentAction = null;
			remainingTicks = 0;
			movement.clear();
		}
		enqueueFirst(action, limit);
	}

	public boolean tick()
	{
		return tick(null);
	}

	public boolean tick(WorldPoint playerPosition)
	{
		reconcileSpawn();
		previousPosition = position;
		if (overheadTicks > 0 && --overheadTicks == 0)
		{
			overheadText = null;
		}

		if (currentAction == null)
		{
			startNext();
			if (currentAction == null)
			{
				return false;
			}
		}

		if (currentAction.getType() == ActivityType.NAVIGATE)
		{
			if (!movement.isEmpty())
			{
				WorldPoint next = movement.peekFirst();
				if (pathfinder == null || !pathfinder.canStep(position, next))
				{
					WorldPoint target = navigationTarget;
					boolean exact = navigationExact;
					DraynorLocation destination = currentAction.getDestination();
					if (target == null || !beginNavigation(destination, target, exact))
					{
						failNavigation(destination);
					}
					else if (movement.isEmpty())
					{
						location = destination;
						currentAction = null;
						clearNavigation();
					}
					else if (!pathfinder.canStep(position, movement.peekFirst()))
					{
						// Re-planning produced a step we still cannot take (e.g. the puppet is wedged on
						// a tile with no escape). Abort to idle instead of looping forever on this tile.
						WorldPoint blocked = movement.peekFirst();
						log.debug("Navigation stuck for {}: position {} (standable={}) cannot step to {} "
							+ "(standable={}); aborting", getProfile().getName(), position,
							standable(position), blocked, standable(blocked));
						failNavigation(destination);
					}
					return true;
				}
				position = movement.removeFirst();
			}
			if (movement.isEmpty())
			{
				location = currentAction.getDestination();
				currentAction = null;
				clearNavigation();
			}
		}
		else if (currentAction.getType() == ActivityType.FOLLOW)
		{
			tickFollow(playerPosition);
		}
		else if (--remainingTicks <= 0)
		{
			currentAction = null;
		}
		return true;
	}

	private void startNext()
	{
		currentAction = queue.pollFirst();
		if (currentAction == null)
		{
			startedAction = null;
			activityFacing = null;
			return;
		}

		ActivityType resourceActivity = currentAction.getDestination() == null
			? null : currentAction.getDestination().resourceActivity();
		if (currentAction.getType() != ActivityType.NAVIGATE && resourceActivity == currentAction.getType())
		{
			ResourceTarget target = locateResource(currentAction.getDestination());
			if (target != null)
			{
				activityFacing = target.getFace();
				if (!position.equals(target.getStand()))
				{
					SimAction activity = currentAction;
					queue.addFirst(activity);
					currentAction = SimAction.navigate(activity.getDestination());
					startedAction = currentAction;
					if (!beginNavigation(activity.getDestination(), target.getStand(), true))
					{
						failNavigation(activity.getDestination());
					}
					return;
				}
			}
			else
			{
				activityFacing = null;
			}
		}
		else if (currentAction.getType() != ActivityType.NAVIGATE)
		{
			activityFacing = null;
			clearNavigation();
		}

		startedAction = currentAction;
		remainingTicks = Math.max(1, currentAction.getDurationTicks());
		if (currentAction.getType() == ActivityType.FOLLOW)
		{
			movement.clear();
			lastFollowTarget = null;
			followFailures = 0;
			return;
		}
		if (currentAction.getType() == ActivityType.NAVIGATE)
		{
			DraynorLocation destination = currentAction.getDestination();
			ResourceTarget target = locateResource(destination);
			activityFacing = target == null ? null : target.getFace();
			if (!beginNavigation(destination, target == null ? destination.getPoint() : target.getStand(), target != null))
			{
				failNavigation(destination);
			}
		}
	}

	private ResourceTarget locateResource(DraynorLocation destination)
	{
		ActivityType activity = destination == null ? null : destination.resourceActivity();
		return activity == null || resourceLocator == null ? null
			: resourceLocator.locate(activity, destination.getPoint(), position, placementIndex);
	}

	private boolean beginNavigation(DraynorLocation destination, WorldPoint target, boolean exact)
	{
		if (pathfinder == null || target == null)
		{
			return false;
		}
		PathResult result = exact ? pathfinder.findPath(position, target) : pathfinder.findPathNear(position, target);
		if (!result.isFound())
		{
			log.debug("No path for {}: {} -> {} (exact={}, status={})", getProfile().getName(),
				position, target, exact, result.getStatus());
			return false;
		}
		movement.clear();
		movement.addAll(result.getPath());
		navigationTarget = target;
		navigationExact = exact;
		remainingTicks = Math.max(1, movement.size());
		return true;
	}

	/**
	 * Validates the spawn/restore tile once the pathfinder is available. A puppet's initial
	 * position comes from a persisted tile or a logical {@link DraynorLocation}'s authored point
	 * (e.g. a fishing label that sits on the water), neither of which is collision-checked. If the
	 * tile is not standable, snap to the nearest standable tile so the puppet is never rendered or
	 * animated on water/blocked terrain.
	 */
	private void reconcileSpawn()
	{
		if (spawnReconciled || pathfinder == null)
		{
			return;
		}
		spawnReconciled = true;
		if (standable(position))
		{
			return;
		}
		WorldPoint snapped = pathfinder.nearestStandable(position);
		if (snapped != null)
		{
			position = snapped;
			previousPosition = snapped;
		}
	}

	private boolean standable(WorldPoint tile)
	{
		// Probe standability through the Pathfinder interface (a zero-length path resolves iff the
		// tile is standable and in-bounds), avoiding a CollisionMap dependency in this package.
		return pathfinder != null && tile != null && pathfinder.findPath(tile, tile).isFound();
	}

	private void failNavigation(DraynorLocation destination)
	{
		currentAction = null;
		startedAction = null;
		remainingTicks = 0;
		movement.clear();
		activityFacing = null;
		clearNavigation();
		SimAction dependent = queue.peekFirst();
		if (dependent != null && dependent.getDestination() == destination
			&& dependent.getType() != ActivityType.NAVIGATE)
		{
			queue.removeFirst();
		}
	}

	private void tickFollow(WorldPoint playerPosition)
	{
		if (playerPosition == null || !DraynorLocation.isInZone(playerPosition)
			|| position.distanceTo2D(playerPosition) > FOLLOW_MAX_DISTANCE)
		{
			finishFollow();
			return;
		}

		activityFacing = playerPosition;
		int distance = position.distanceTo2D(playerPosition);
		if (distance <= FOLLOW_DISTANCE)
		{
			movement.clear();
			lastFollowTarget = playerPosition;
			followFailures = 0;
		}
		else if (movement.isEmpty() || !playerPosition.equals(lastFollowTarget))
		{
			if (pathfinder == null)
			{
				recordFollowFailure(playerPosition);
				return;
			}
			PathResult result = pathfinder.findPathNear(position, playerPosition);
			if (!result.isFound())
			{
				recordFollowFailure(playerPosition);
				return;
			}
			List<WorldPoint> route = new java.util.ArrayList<>(result.getPath());
			while (!route.isEmpty() && route.get(route.size() - 1).distanceTo2D(playerPosition) < FOLLOW_DISTANCE)
			{
				route.remove(route.size() - 1);
			}
			if (route.isEmpty())
			{
				recordFollowFailure(playerPosition);
				return;
			}
			movement.clear();
			movement.addAll(route);
			lastFollowTarget = playerPosition;
			followFailures = 0;
		}

		if (!movement.isEmpty())
		{
			WorldPoint next = movement.peekFirst();
			if (pathfinder == null || !pathfinder.canStep(position, next))
			{
				recordFollowFailure(playerPosition);
				return;
			}
			position = movement.removeFirst();
		}
		if (--remainingTicks <= 0)
		{
			finishFollow();
		}
	}

	private void recordFollowFailure(WorldPoint playerPosition)
	{
		movement.clear();
		lastFollowTarget = playerPosition;
		if (++followFailures >= FOLLOW_MAX_FAILURES || --remainingTicks <= 0)
		{
			finishFollow();
		}
	}

	private void finishFollow()
	{
		currentAction = null;
		remainingTicks = 0;
		movement.clear();
		activityFacing = null;
		lastFollowTarget = null;
		followFailures = 0;
	}

	private void clearNavigation()
	{
		navigationTarget = null;
		navigationExact = false;
	}

	public SimAction consumeStartedAction()
	{
		SimAction action = startedAction;
		startedAction = null;
		return action;
	}

	public String getOverheadText()
	{
		return overheadText;
	}

	public void showSpeech(String text)
	{
		overheadText = text;
		overheadTicks = 6;
	}

	public long getLastSocialAt()
	{
		return lastSocialAt;
	}

	public void setLastSocialAt(long lastSocialAt)
	{
		this.lastSocialAt = lastSocialAt;
	}

	public boolean isRoutineInFlight()
	{
		return routineInFlight;
	}

	public void setRoutineInFlight(boolean routineInFlight)
	{
		this.routineInFlight = routineInFlight;
	}

	public boolean isSocialInFlight()
	{
		return socialInFlight;
	}

	public void setSocialInFlight(boolean socialInFlight)
	{
		this.socialInFlight = socialInFlight;
	}

	public boolean isFollowing()
	{
		if (currentAction != null && currentAction.getType() == ActivityType.FOLLOW)
		{
			return true;
		}
		return queue.stream().anyMatch(action -> action.getType() == ActivityType.FOLLOW);
	}

	public void stopFollowing()
	{
		queue.removeIf(action -> action.getType() == ActivityType.FOLLOW);
		if (currentAction != null && currentAction.getType() == ActivityType.FOLLOW)
		{
			finishFollow();
		}
	}

	public List<SimAction> snapshotSchedule()
	{
		List<SimAction> actions = new java.util.ArrayList<>();
		if (currentAction != null && !currentAction.isConversationAction()
			&& currentAction.getType() != ActivityType.FOLLOW)
		{
			actions.add(currentAction);
		}
		for (SimAction action : queue)
		{
			if (!action.isConversationAction() && action.getType() != ActivityType.FOLLOW)
			{
				actions.add(action);
			}
		}
		return actions;
	}

	public void cancelConversationActions(long conversationId)
	{
		queue.removeIf(action -> action.getConversationId() == conversationId);
		if (currentAction != null && currentAction.getConversationId() == conversationId)
		{
			currentAction = null;
			remainingTicks = 0;
		}
		if (startedAction != null && startedAction.getConversationId() == conversationId)
		{
			startedAction = null;
		}
	}
}
