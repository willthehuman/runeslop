package io.github.willthehuman.runeslop.sim;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.runelite.api.coords.WorldPoint;

public class AgentRecord
{
	private AgentProfile profile;
	private AgentMemory memory = new AgentMemory();
	private DraynorLocation home;
	private DraynorLocation lastLocation;
	private WorldPoint lastPosition;
	private List<SimAction> queuedActions = new ArrayList<>();
	private Map<String, Integer> relationships = new LinkedHashMap<>();

	public AgentRecord()
	{
	}

	public AgentRecord(AgentProfile profile, DraynorLocation home)
	{
		this.profile = profile;
		this.home = home;
	}

	public AgentProfile getProfile()
	{
		return profile;
	}

	public AgentMemory getMemory()
	{
		return memory;
	}

	public DraynorLocation getHome()
	{
		return home;
	}

	public Map<String, Integer> getRelationships()
	{
		return relationships;
	}

	public DraynorLocation getLastLocation()
	{
		return lastLocation;
	}

	public void setLastLocation(DraynorLocation lastLocation)
	{
		this.lastLocation = lastLocation;
	}

	public WorldPoint getLastPosition()
	{
		return lastPosition;
	}

	public void setLastPosition(WorldPoint lastPosition)
	{
		this.lastPosition = lastPosition;
	}

	public List<SimAction> getQueuedActions()
	{
		return queuedActions;
	}

	public void setQueuedActions(List<SimAction> queuedActions)
	{
		this.queuedActions = queuedActions == null ? new ArrayList<>() : new ArrayList<>(queuedActions);
	}
}
