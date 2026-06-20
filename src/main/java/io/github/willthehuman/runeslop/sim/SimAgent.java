package io.github.willthehuman.runeslop.sim;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import net.runelite.api.coords.WorldPoint;

public class SimAgent
{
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
	private boolean routineInFlight;
	private boolean socialInFlight;
	private WorldPoint activityFacing;

	public SimAgent(AgentRecord record)
	{
		this.record = record;
		this.location = record.getLastLocation() == null ? record.getHome() : record.getLastLocation();
		this.position = location.getPoint();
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

	public AgentRecord getRecord()
	{
		return record;
	}

	public AgentProfile getProfile()
	{
		return record.getProfile();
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
				position = movement.removeFirst();
			}
			if (movement.isEmpty())
			{
				location = currentAction.getDestination();
				currentAction = null;
			}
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
					beginNavigation(activity.getDestination(), target.getStand());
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
		}

		startedAction = currentAction;
		remainingTicks = Math.max(1, currentAction.getDurationTicks());
		if (currentAction.getType() == ActivityType.NAVIGATE)
		{
			DraynorLocation destination = currentAction.getDestination();
			ResourceTarget target = locateResource(destination);
			activityFacing = target == null ? null : target.getFace();
			beginNavigation(destination, target == null ? destination.getPoint() : target.getStand());
		}
	}

	private ResourceTarget locateResource(DraynorLocation destination)
	{
		ActivityType activity = destination == null ? null : destination.resourceActivity();
		return activity == null || resourceLocator == null ? null
			: resourceLocator.locate(activity, destination.getPoint(), position);
	}

	private void beginNavigation(DraynorLocation destination, WorldPoint target)
	{
		List<WorldPoint> path = pathfinder != null
			? pathfinder.path(position, target)
			: target.equals(destination.getPoint())
				? DraynorMap.path(location, destination) : straightLine(position, target);
		movement.clear();
		movement.addAll(path);
		remainingTicks = Math.max(1, movement.size());
	}

	private static List<WorldPoint> straightLine(WorldPoint from, WorldPoint to)
	{
		List<WorldPoint> tiles = new java.util.ArrayList<>();
		WorldPoint cursor = from;
		while (!cursor.equals(to))
		{
			int dx = Integer.compare(to.getX(), cursor.getX());
			int dy = Integer.compare(to.getY(), cursor.getY());
			cursor = new WorldPoint(cursor.getX() + dx, cursor.getY() + dy, to.getPlane());
			tiles.add(cursor);
		}
		return tiles;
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
		overheadTicks = 10;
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

	public List<SimAction> snapshotSchedule()
	{
		List<SimAction> actions = new java.util.ArrayList<>();
		if (currentAction != null && !currentAction.isConversationAction())
		{
			actions.add(currentAction);
		}
		for (SimAction action : queue)
		{
			if (!action.isConversationAction())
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
