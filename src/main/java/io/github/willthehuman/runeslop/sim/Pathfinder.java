package io.github.willthehuman.runeslop.sim;

import java.util.List;
import net.runelite.api.coords.WorldPoint;

/**
 * Produces a tile-by-tile movement path from one world point to another. Implementations may
 * be collision-aware or a simple straight line. The returned list excludes {@code from} and
 * ends at (or adjacent to) {@code to}; it is never null. An empty list means "no movement".
 */
public interface Pathfinder
{
	/**
	 * Attempts an exact collision-aware path. Unlike {@link #path}, this never substitutes a
	 * straight line or snaps the destination, so callers can safely test reachability.
	 */
	PathResult findPath(WorldPoint from, WorldPoint to);

	List<WorldPoint> path(WorldPoint from, WorldPoint to);
}
