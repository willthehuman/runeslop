package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.List;

public class CastState
{
	public static final int CURRENT_SCHEMA = 1;

	private int schemaVersion = CURRENT_SCHEMA;
	private List<AgentRecord> agents = new ArrayList<>();

	public CastState()
	{
	}

	public CastState(List<AgentRecord> agents)
	{
		this.agents = new ArrayList<>(agents);
	}

	public int getSchemaVersion()
	{
		return schemaVersion;
	}

	public List<AgentRecord> getAgents()
	{
		return agents;
	}

	public boolean isValid()
	{
		return schemaVersion == CURRENT_SCHEMA && agents != null && !agents.isEmpty();
	}
}
