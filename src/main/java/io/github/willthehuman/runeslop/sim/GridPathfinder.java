package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.coords.WorldPoint;

/**
 * Collision-aware A* over a {@link CollisionMap}. Routes puppets around water, walls and objects
 * instead of straight-lining through them. Unavailable and unreachable routes are reported to
 * the caller so a puppet never crosses blocked terrain as a fallback.
 */
public class GridPathfinder implements Pathfinder
{
	private static final int SEARCH_MARGIN = 14;
	private static final int MAX_SNAP = 5;
	private static final int MAX_EXPANSIONS = 8000;
	private static final int CARDINAL_COST = 10;
	private static final int DIAGONAL_COST = 14;

	private final CollisionMap collision;

	public GridPathfinder(CollisionMap collision)
	{
		this.collision = collision;
	}

	@Override
	public List<WorldPoint> path(WorldPoint from, WorldPoint to)
	{
		PathResult result = findPathNear(from, to);
		return result.isFound() ? result.getPath() : Collections.emptyList();
	}

	@Override
	public PathResult findPath(WorldPoint from, WorldPoint to)
	{
		if (from == null || to == null || from.getPlane() != to.getPlane())
		{
			return PathResult.unavailable();
		}
		if (collision.flagsAt(from) == CollisionMap.OUT_OF_BOUNDS
			|| collision.flagsAt(to) == CollisionMap.OUT_OF_BOUNDS)
		{
			return PathResult.unavailable();
		}
		if (!collision.isStandable(to))
		{
			return PathResult.unreachable();
		}
		return routeTo(from, to);
	}

	@Override
	public PathResult findPathNear(WorldPoint from, WorldPoint to)
	{
		if (from == null || to == null || from.getPlane() != to.getPlane())
		{
			return PathResult.unavailable();
		}
		if (collision.flagsAt(from) == CollisionMap.OUT_OF_BOUNDS
			|| collision.flagsAt(to) == CollisionMap.OUT_OF_BOUNDS)
		{
			return PathResult.unavailable();
		}
		WorldPoint goal = snapToWalkable(to, from.getPlane());
		return goal == null ? PathResult.unreachable() : routeTo(from, goal);
	}

	@Override
	public WorldPoint nearestStandable(WorldPoint origin)
	{
		if (origin == null || collision.flagsAt(origin) == CollisionMap.OUT_OF_BOUNDS)
		{
			return null;
		}
		return snapToWalkable(origin, origin.getPlane());
	}

	@Override
	public boolean canStep(WorldPoint from, WorldPoint to)
	{
		if (from == null || to == null || from.getPlane() != to.getPlane())
		{
			return false;
		}
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		if (Math.max(Math.abs(dx), Math.abs(dy)) != 1 || !collision.isStandable(to))
		{
			return false;
		}
		// A puppet can always move off the tile it occupies onto a standable neighbour, even if its
		// current tile is flagged solid (e.g. it spawned on an object/decoration). This mirrors the
		// escape route in routeTo; it never relaxes stepping *into* a blocked tile.
		if (!collision.isStandable(from))
		{
			return true;
		}
		return canStep(from.getX(), from.getY(), dx, dy, from.getPlane());
	}

	private PathResult routeTo(WorldPoint from, WorldPoint to)
	{
		if (from.equals(to))
		{
			return PathResult.found(Collections.emptyList());
		}
		if (!collision.isStandable(from))
		{
			List<WorldPoint> best = null;
			for (int dx = -1; dx <= 1; dx++)
			{
				for (int dy = -1; dy <= 1; dy++)
				{
					if (dx == 0 && dy == 0)
					{
						continue;
					}
					WorldPoint escape = new WorldPoint(from.getX() + dx, from.getY() + dy, from.getPlane());
					if (!collision.isStandable(escape))
					{
						continue;
					}
					List<WorldPoint> route = escape.equals(to) ? new ArrayList<>() : astar(escape, to, from.getPlane());
					if (route != null)
					{
						route.add(0, escape);
						if (best == null || route.size() < best.size())
						{
							best = route;
						}
					}
				}
			}
			return best == null ? PathResult.unreachable() : PathResult.found(best);
		}
		List<WorldPoint> exact = astar(from, to, from.getPlane());
		return exact == null ? PathResult.unreachable() : PathResult.found(exact);
	}

	private List<WorldPoint> astar(WorldPoint from, WorldPoint goal, int plane)
	{
		int minX = Math.min(from.getX(), goal.getX()) - SEARCH_MARGIN;
		int maxX = Math.max(from.getX(), goal.getX()) + SEARCH_MARGIN;
		int minY = Math.min(from.getY(), goal.getY()) - SEARCH_MARGIN;
		int maxY = Math.max(from.getY(), goal.getY()) + SEARCH_MARGIN;

		Map<Long, Long> cameFrom = new HashMap<>();
		Map<Long, Integer> gScore = new HashMap<>();
		PriorityQueue<long[]> open = new PriorityQueue<>(Comparator.comparingLong(node -> node[1]));
		Set<Long> closed = new HashSet<>();

		long start = key(from.getX(), from.getY());
		long target = key(goal.getX(), goal.getY());
		gScore.put(start, 0);
		open.add(new long[]{start, heuristic(from.getX(), from.getY(), goal.getX(), goal.getY())});

		int expansions = 0;
		while (!open.isEmpty() && expansions++ < MAX_EXPANSIONS)
		{
			long current = open.poll()[0];
			if (!closed.add(current))
			{
				continue;
			}
			if (current == target)
			{
				return reconstruct(cameFrom, current, plane);
			}
			int cx = unpackX(current);
			int cy = unpackY(current);
			int currentG = gScore.getOrDefault(current, Integer.MAX_VALUE);

			for (int dx = -1; dx <= 1; dx++)
			{
				for (int dy = -1; dy <= 1; dy++)
				{
					if (dx == 0 && dy == 0)
					{
						continue;
					}
					int nx = cx + dx;
					int ny = cy + dy;
					if (nx < minX || nx > maxX || ny < minY || ny > maxY)
					{
						continue;
					}
					if (!canStep(cx, cy, dx, dy, plane))
					{
						continue;
					}
					long neighbor = key(nx, ny);
					int tentative = currentG + (dx != 0 && dy != 0 ? DIAGONAL_COST : CARDINAL_COST);
					if (tentative < gScore.getOrDefault(neighbor, Integer.MAX_VALUE))
					{
						cameFrom.put(neighbor, current);
						gScore.put(neighbor, tentative);
						open.add(new long[]{neighbor, tentative + heuristic(nx, ny, goal.getX(), goal.getY())});
					}
				}
			}
		}
		return null;
	}

	private List<WorldPoint> reconstruct(Map<Long, Long> cameFrom, long target, int plane)
	{
		List<WorldPoint> tiles = new ArrayList<>();
		long node = target;
		while (cameFrom.containsKey(node))
		{
			tiles.add(new WorldPoint(unpackX(node), unpackY(node), plane));
			node = cameFrom.get(node);
		}
		Collections.reverse(tiles);
		return tiles;
	}

	private WorldPoint snapToWalkable(WorldPoint goal, int plane)
	{
		if (standable(goal.getX(), goal.getY(), plane))
		{
			return goal;
		}
		for (int radius = 1; radius <= MAX_SNAP; radius++)
		{
			WorldPoint best = null;
			int bestDistance = Integer.MAX_VALUE;
			for (int dx = -radius; dx <= radius; dx++)
			{
				for (int dy = -radius; dy <= radius; dy++)
				{
					if (Math.max(Math.abs(dx), Math.abs(dy)) != radius)
					{
						continue;
					}
					int x = goal.getX() + dx;
					int y = goal.getY() + dy;
					if (standable(x, y, plane))
					{
						int distance = dx * dx + dy * dy;
						if (distance < bestDistance)
						{
							bestDistance = distance;
							best = new WorldPoint(x, y, plane);
						}
					}
				}
			}
			if (best != null)
			{
				return best;
			}
		}
		return null;
	}

	private boolean canStep(int x, int y, int dx, int dy, int plane)
	{
		if (dx == 0 || dy == 0)
		{
			return canCardinal(x, y, dx, dy, plane);
		}
		return canDiagonal(x, y, dx, dy, plane);
	}

	private boolean canCardinal(int x, int y, int dx, int dy, int plane)
	{
		int nx = x + dx;
		int ny = y + dy;
		if (!standable(nx, ny, plane))
		{
			return false;
		}
		int from = flags(x, y, plane);
		int to = flags(nx, ny, plane);
		if (dy == 1)
		{
			return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_NORTH) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH);
		}
		if (dy == -1)
		{
			return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_NORTH);
		}
		if (dx == 1)
		{
			return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_EAST) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_WEST);
		}
		return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_WEST) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_EAST);
	}

	private boolean canDiagonal(int x, int y, int dx, int dy, int plane)
	{
		if (!standable(x + dx, y + dy, plane))
		{
			return false;
		}
		// Require both orthogonal corners to be traversable so puppets never clip a wall corner.
		if (!(canCardinal(x, y, dx, 0, plane) && canCardinal(x, y, 0, dy, plane)
			&& canCardinal(x + dx, y, 0, dy, plane) && canCardinal(x, y + dy, dx, 0, plane)))
		{
			return false;
		}
		int from = flags(x, y, plane);
		int to = flags(x + dx, y + dy, plane);
		if (dx == 1 && dy == 1)
		{
			return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_NORTH_EAST) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH_WEST);
		}
		if (dx == -1 && dy == 1)
		{
			return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_NORTH_WEST) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH_EAST);
		}
		if (dx == 1 && dy == -1)
		{
			return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH_EAST) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_NORTH_WEST);
		}
		return clear(from, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH_WEST) && clear(to, CollisionDataFlag.BLOCK_MOVEMENT_NORTH_EAST);
	}

	private boolean standable(int x, int y, int plane)
	{
		return collision.isStandable(x, y, plane);
	}

	private int flags(int x, int y, int plane)
	{
		return collision.flagsAt(x, y, plane);
	}

	private static boolean clear(int flags, int mask)
	{
		return (flags & mask) == 0;
	}

	private static int heuristic(int x, int y, int gx, int gy)
	{
		int dx = Math.abs(x - gx);
		int dy = Math.abs(y - gy);
		return CARDINAL_COST * Math.max(dx, dy) + (DIAGONAL_COST - CARDINAL_COST) * Math.min(dx, dy);
	}

	private static long key(int x, int y)
	{
		return ((long) (x & 0xFFFF) << 16) | (y & 0xFFFF);
	}

	private static int unpackX(long key)
	{
		return (int) ((key >> 16) & 0xFFFF);
	}

	private static int unpackY(long key)
	{
		return (int) (key & 0xFFFF);
	}
}
