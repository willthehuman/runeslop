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
		startedAction = currentAction;
		if (currentAction == null)
		{
			return;
		}

		remainingTicks = Math.max(1, currentAction.getDurationTicks());
		if (currentAction.getType() == ActivityType.NAVIGATE)
		{
			List<WorldPoint> path = DraynorMap.path(location, currentAction.getDestination());
			movement.clear();
			movement.addAll(path);
		}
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
		if (currentAction != null)
		{
			actions.add(currentAction);
		}
		actions.addAll(queue);
		return actions;
	}
}
