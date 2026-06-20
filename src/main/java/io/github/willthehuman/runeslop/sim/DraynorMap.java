package io.github.willthehuman.runeslop.sim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.runelite.api.coords.WorldPoint;

public final class DraynorMap
{
	private static final Map<DraynorLocation, List<DraynorLocation>> EDGES = new EnumMap<>(DraynorLocation.class);

	static
	{
		connect(DraynorLocation.BANK_NORTH, DraynorLocation.BANK_SOUTH);
		connect(DraynorLocation.BANK_SOUTH, DraynorLocation.BANK_DOOR);
		connect(DraynorLocation.BANK_DOOR, DraynorLocation.CROSSROADS);
		connect(DraynorLocation.CROSSROADS, DraynorLocation.VILLAGE_SQUARE);
		connect(DraynorLocation.VILLAGE_SQUARE, DraynorLocation.MARKET);
		connect(DraynorLocation.CROSSROADS, DraynorLocation.WILLOW_NORTH);
		connect(DraynorLocation.WILLOW_NORTH, DraynorLocation.WILLOW_SOUTH);
		connect(DraynorLocation.WILLOW_SOUTH, DraynorLocation.FISHING_NORTH);
		connect(DraynorLocation.FISHING_NORTH, DraynorLocation.FISHING_SOUTH);
	}

	private DraynorMap()
	{
	}

	private static void connect(DraynorLocation a, DraynorLocation b)
	{
		EDGES.computeIfAbsent(a, ignored -> new ArrayList<>()).add(b);
		EDGES.computeIfAbsent(b, ignored -> new ArrayList<>()).add(a);
	}

	public static List<WorldPoint> path(DraynorLocation from, DraynorLocation to)
	{
		if (from == to)
		{
			return Collections.emptyList();
		}

		Deque<DraynorLocation> open = new ArrayDeque<>();
		Map<DraynorLocation, DraynorLocation> previous = new HashMap<>();
		open.add(from);
		previous.put(from, from);
		while (!open.isEmpty() && !previous.containsKey(to))
		{
			DraynorLocation current = open.removeFirst();
			for (DraynorLocation next : EDGES.getOrDefault(current, Collections.emptyList()))
			{
				if (!previous.containsKey(next))
				{
					previous.put(next, current);
					open.addLast(next);
				}
			}
		}

		if (!previous.containsKey(to))
		{
			return Collections.singletonList(to.getPoint());
		}

		List<DraynorLocation> nodes = new ArrayList<>();
		for (DraynorLocation at = to; at != from; at = previous.get(at))
		{
			nodes.add(at);
		}
		Collections.reverse(nodes);

		List<WorldPoint> tiles = new ArrayList<>();
		WorldPoint cursor = from.getPoint();
		for (DraynorLocation node : nodes)
		{
			WorldPoint target = node.getPoint();
			while (!cursor.equals(target))
			{
				int dx = Integer.compare(target.getX(), cursor.getX());
				int dy = Integer.compare(target.getY(), cursor.getY());
				cursor = new WorldPoint(cursor.getX() + dx, cursor.getY() + dy, 0);
				tiles.add(cursor);
			}
		}
		return tiles;
	}
}
