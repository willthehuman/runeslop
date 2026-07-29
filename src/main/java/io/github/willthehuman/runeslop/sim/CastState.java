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
		if (schemaVersion != CURRENT_SCHEMA || agents == null || agents.isEmpty())
		{
			return false;
		}
		for (AgentRecord agent : agents)
		{
			// Reject stale saves whose fields no longer deserialize (e.g. an AppearancePreset
			// that was removed becomes null via Gson); the loader then regenerates the cast.
			if (agent == null || agent.getHome() == null || agent.getProfile() == null
				|| agent.getProfile().getId() == null || agent.getProfile().getAppearance() == null
				|| agent.getProfile().getName() == null || agent.getProfile().getName().trim().isEmpty())
			{
				return false;
			}
			if (agent.getQueuedActions() != null)
			{
				for (SimAction action : agent.getQueuedActions())
				{
					if (action == null || action.getType() == null)
					{
						return false;
					}
				}
			}
		}
		return true;
	}
}
