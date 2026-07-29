package io.github.willthehuman.runeslop.sim;

import net.runelite.api.coords.WorldPoint;

public interface ResourceLocator
{
	ResourceTarget locate(ActivityType activity, WorldPoint anchor, WorldPoint actorPosition);

	default ResourceTarget locate(ActivityType activity, WorldPoint anchor, WorldPoint actorPosition,
		int placementIndex)
	{
		return locate(activity, anchor, actorPosition);
	}
}
