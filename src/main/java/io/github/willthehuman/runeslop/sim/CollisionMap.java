package io.github.willthehuman.runeslop.sim;

import net.runelite.api.CollisionDataFlag;
import net.runelite.api.coords.WorldPoint;

/**
 * Supplies raw collision flags for a world tile (see {@link net.runelite.api.CollisionDataFlag}).
 * Returns {@link #OUT_OF_BOUNDS} for tiles outside the currently loaded scene. Implementations
 * that read the live client must only be invoked on the client thread.
 */
public interface CollisionMap
{
	int OUT_OF_BOUNDS = -1;
	int SOLID_MASK = CollisionDataFlag.BLOCK_MOVEMENT_FULL
		| CollisionDataFlag.BLOCK_MOVEMENT_OBJECT
		| CollisionDataFlag.BLOCK_MOVEMENT_FLOOR
		| CollisionDataFlag.BLOCK_MOVEMENT_FLOOR_DECORATION;

	int flagsAt(WorldPoint tile);

	default int flagsAt(int x, int y, int plane)
	{
		return flagsAt(new WorldPoint(x, y, plane));
	}

	default boolean isStandable(WorldPoint tile)
	{
		int flags = flagsAt(tile);
		return flags != OUT_OF_BOUNDS && (flags & SOLID_MASK) == 0;
	}

	default boolean isStandable(int x, int y, int plane)
	{
		int flags = flagsAt(x, y, plane);
		return flags != OUT_OF_BOUNDS && (flags & SOLID_MASK) == 0;
	}
}
