package io.github.willthehuman.runeslop.world;

import io.github.willthehuman.runeslop.sim.CollisionMap;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;

/**
 * Reads live walkability flags from the client's collision maps. Must only be called on the
 * client thread; it is, via {@code SimAgent.startNext} during {@code engine.tick()}.
 */
public class ClientCollisionMap implements CollisionMap
{
	private final Client client;

	public ClientCollisionMap(Client client)
	{
		this.client = client;
	}

	@Override
	public int flagsAt(WorldPoint tile)
	{
		return tile == null ? OUT_OF_BOUNDS : flagsAt(tile.getX(), tile.getY(), tile.getPlane());
	}

	@Override
	public int flagsAt(int x, int y, int plane)
	{
		WorldView worldView = client.getTopLevelWorldView();
		if (worldView == null)
		{
			return OUT_OF_BOUNDS;
		}
		CollisionData[] maps = worldView.getCollisionMaps();
		if (maps == null || plane < 0 || plane >= maps.length || maps[plane] == null)
		{
			return OUT_OF_BOUNDS;
		}
		int sceneX = x - worldView.getBaseX();
		int sceneY = y - worldView.getBaseY();
		int[][] flags = maps[plane].getFlags();
		if (flags == null || sceneX < 0 || sceneY < 0 || sceneX >= flags.length
			|| flags[sceneX] == null || sceneY >= flags[sceneX].length)
		{
			return OUT_OF_BOUNDS;
		}
		return flags[sceneX][sceneY];
	}
}
