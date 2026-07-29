package io.github.willthehuman.runeslop.sim;

/**
 * A compact, client-free snapshot of live game context, captured on the client thread and fed
 * into prompts on the local lane only. Holds primitives only so {@code sim/} stays unit-testable
 * and no game data type leaks toward a third-party provider.
 */
public final class WorldSnapshot
{
	private static final WorldSnapshot EMPTY = new WorldSnapshot(0);

	private final int nearbyRealPlayers;

	public WorldSnapshot(int nearbyRealPlayers)
	{
		this.nearbyRealPlayers = Math.max(0, nearbyRealPlayers);
	}

	public static WorldSnapshot empty()
	{
		return EMPTY;
	}

	public int getNearbyRealPlayers()
	{
		return nearbyRealPlayers;
	}

	/**
	 * A short, in-character prompt fragment, or empty when there is nothing notable to mention.
	 */
	public String summary()
	{
		if (nearbyRealPlayers <= 0)
		{
			return "";
		}
		return "Real players nearby: " + nearbyRealPlayers + ".";
	}
}
