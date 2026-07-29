package io.github.willthehuman.runeslop.sim;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.coords.WorldPoint;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class GridPathfinderTest
{
	private static final int MIN_X = 3080;
	private static final int MAX_X = 3100;
	private static final int MIN_Y = 3220;
	private static final int MAX_Y = 3240;

	@Test
	public void routesAroundBlockedStrip()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		// Vertical wall at x=3090 from y=3225..3235, with a gap at y=3236.
		for (int y = 3225; y <= 3235; y++)
		{
			map.block(3090, y);
		}
		GridPathfinder finder = new GridPathfinder(map);

		WorldPoint from = new WorldPoint(3085, 3230, 0);
		WorldPoint to = new WorldPoint(3095, 3230, 0);
		List<WorldPoint> path = finder.path(from, to);

		assertFalse("expected a path around the wall", path.isEmpty());
		assertEquals(to, path.get(path.size() - 1));
		assertContiguousFrom(from, path);
		for (WorldPoint tile : path)
		{
			assertFalse("path must not enter a blocked tile " + tile, map.isBlocked(tile.getX(), tile.getY()));
		}
	}

	@Test
	public void snapsGoalOutOfBlockedTile()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		map.block(3095, 3230); // the authored goal sits in "water"
		GridPathfinder finder = new GridPathfinder(map);

		WorldPoint from = new WorldPoint(3085, 3230, 0);
		WorldPoint goal = new WorldPoint(3095, 3230, 0);
		List<WorldPoint> path = finder.path(from, goal);

		assertFalse(path.isEmpty());
		WorldPoint end = path.get(path.size() - 1);
		assertFalse("must not stand in the blocked goal tile", map.isBlocked(end.getX(), end.getY()));
		assertTrue("snapped tile should be adjacent to the goal", end.distanceTo2D(goal) <= 2);
	}

	@Test
	public void neverFallsBackThroughBlockedTerrain()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		// Fully wall off the goal so A* cannot reach it.
		for (int dx = -1; dx <= 1; dx++)
		{
			for (int dy = -1; dy <= 1; dy++)
			{
				if (dx != 0 || dy != 0)
				{
					map.block(3095 + dx, 3230 + dy);
				}
			}
		}
		GridPathfinder finder = new GridPathfinder(map);

		WorldPoint from = new WorldPoint(3085, 3230, 0);
		WorldPoint to = new WorldPoint(3095, 3230, 0);
		List<WorldPoint> path = finder.path(from, to);
		PathResult exact = finder.findPath(from, to);

		assertTrue(path.isEmpty());
		assertEquals(PathResult.Status.UNREACHABLE, exact.getStatus());
	}

	@Test
	public void revalidatesEachAdjacentStepAgainstCurrentCollision()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		GridPathfinder finder = new GridPathfinder(map);
		WorldPoint from = new WorldPoint(3085, 3230, 0);
		WorldPoint next = new WorldPoint(3086, 3230, 0);

		assertTrue(finder.canStep(from, next));
		map.block(next.getX(), next.getY());
		assertFalse(finder.canStep(from, next));
		assertFalse(finder.canStep(from, new WorldPoint(3087, 3230, 0)));
	}

	@Test
	public void canStepOffABlockedTileButNotIntoOne()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		GridPathfinder finder = new GridPathfinder(map);
		WorldPoint stuck = new WorldPoint(3085, 3230, 0);
		WorldPoint escape = new WorldPoint(3086, 3230, 0);
		map.block(stuck.getX(), stuck.getY());

		// A puppet wedged on a solid tile must be allowed to step off onto a standable neighbour.
		assertTrue(finder.canStep(stuck, escape));
		// ...but never the reverse: stepping into the blocked tile stays forbidden.
		assertFalse(finder.canStep(escape, stuck));
	}

	@Test
	public void nearestStandableReturnsOriginWhenAlreadyStandable()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		GridPathfinder finder = new GridPathfinder(map);
		WorldPoint origin = new WorldPoint(3090, 3230, 0);

		assertEquals(origin, finder.nearestStandable(origin));
	}

	@Test
	public void nearestStandableSnapsOffABlockedTile()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		map.block(3090, 3230); // a "water" tile a puppet was placed on
		GridPathfinder finder = new GridPathfinder(map);
		WorldPoint origin = new WorldPoint(3090, 3230, 0);

		WorldPoint snapped = finder.nearestStandable(origin);

		assertFalse("must not return the blocked origin", origin.equals(snapped));
		assertFalse("snapped tile must be standable", map.isBlocked(snapped.getX(), snapped.getY()));
		assertEquals("snapped tile should be the closest standable neighbour", 1, snapped.distanceTo2D(origin));
	}

	@Test
	public void nearestStandableReturnsNullWhenSurroundedByBlockedTiles()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		// Block the origin and everything within the snap radius (MAX_SNAP = 5).
		for (int dx = -5; dx <= 5; dx++)
		{
			for (int dy = -5; dy <= 5; dy++)
			{
				map.block(3090 + dx, 3230 + dy);
			}
		}
		GridPathfinder finder = new GridPathfinder(map);

		assertEquals(null, finder.nearestStandable(new WorldPoint(3090, 3230, 0)));
	}

	@Test
	public void nearestStandableReturnsNullOutOfBounds()
	{
		FakeCollisionMap map = new FakeCollisionMap();
		GridPathfinder finder = new GridPathfinder(map);

		assertEquals(null, finder.nearestStandable(new WorldPoint(MIN_X - 5, MIN_Y - 5, 0)));
		assertEquals(null, finder.nearestStandable(null));
	}

	private static void assertContiguousFrom(WorldPoint from, List<WorldPoint> path)
	{
		WorldPoint previous = from;
		for (WorldPoint tile : path)
		{
			int step = Math.max(Math.abs(tile.getX() - previous.getX()), Math.abs(tile.getY() - previous.getY()));
			assertEquals("each move must advance exactly one tile", 1, step);
			previous = tile;
		}
	}

	private static final class FakeCollisionMap implements CollisionMap
	{
		private final Set<Long> blocked = new HashSet<>();

		private void block(int x, int y)
		{
			blocked.add(key(x, y));
		}

		private boolean isBlocked(int x, int y)
		{
			return blocked.contains(key(x, y));
		}

		@Override
		public int flagsAt(WorldPoint tile)
		{
			int x = tile.getX();
			int y = tile.getY();
			if (x < MIN_X || x > MAX_X || y < MIN_Y || y > MAX_Y)
			{
				return OUT_OF_BOUNDS;
			}
			return isBlocked(x, y) ? CollisionDataFlag.BLOCK_MOVEMENT_FULL : 0;
		}

		private static long key(int x, int y)
		{
			return ((long) x << 20) | y;
		}
	}
}
