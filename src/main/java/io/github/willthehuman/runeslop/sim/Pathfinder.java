package io.github.willthehuman.runeslop.sim;

import java.util.List;
import net.runelite.api.coords.WorldPoint;

/**
 * Produces a collision-safe tile-by-tile movement path from one world point to another. The
 * returned list excludes {@code from} and ends at (or adjacent to) {@code to}; it is never null.
 * An empty list means "no movement".
 */
public interface Pathfinder
{
	/**
	 * Attempts an exact collision-aware path. This never substitutes a straight line or snaps
	 * the destination, so callers can safely test reachability.
	 */
	PathResult findPath(WorldPoint from, WorldPoint to);

	/**
	 * Attempts a collision-aware path to the destination or the nearest walkable tile around it.
	 * This never substitutes an unsafe straight line.
	 */
	PathResult findPathNear(WorldPoint from, WorldPoint to);

	/**
	 * Returns the nearest standable tile to {@code origin}: {@code origin} itself when it is
	 * already standable, the closest standable tile within the snap radius otherwise, or
	 * {@code null} if none exists (or {@code origin} is null / out of bounds). Used to keep
	 * puppets off blocked tiles (e.g. water) when they are placed without going through a path.
	 */
	WorldPoint nearestStandable(WorldPoint origin);

	/**
	 * Checks one adjacent movement step against the current collision state.
	 */
	default boolean canStep(WorldPoint from, WorldPoint to)
	{
		if (from == null || to == null || from.getPlane() != to.getPlane()
			|| from.distanceTo2D(to) != 1)
		{
			return false;
		}
		PathResult result = findPath(from, to);
		return result.isFound() && result.getPath().size() == 1 && to.equals(result.getPath().get(0));
	}

	List<WorldPoint> path(WorldPoint from, WorldPoint to);
}
