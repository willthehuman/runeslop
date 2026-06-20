package io.github.willthehuman.runeslop.sim;

import net.runelite.api.coords.WorldPoint;

public interface ResourceLocator
{
	ResourceTarget locate(ActivityType activity, WorldPoint anchor, WorldPoint actorPosition);
}
