package io.github.willthehuman.runeslop.sim;

import net.runelite.api.coords.WorldPoint;

/**
 * Where a puppet should stand and what it should face to use a real in-scene resource:
 * {@code stand} is a walkable tile adjacent to the resource, {@code face} is the resource tile.
 */
public final class ResourceTarget
{
	private final WorldPoint stand;
	private final WorldPoint face;

	public ResourceTarget(WorldPoint stand, WorldPoint face)
	{
		this.stand = stand;
		this.face = face;
	}

	public WorldPoint getStand()
	{
		return stand;
	}

	public WorldPoint getFace()
	{
		return face;
	}
}
