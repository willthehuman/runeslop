package io.github.willthehuman.runeslop.world;

import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.CollisionMap;
import io.github.willthehuman.runeslop.sim.DraynorLocation;
import io.github.willthehuman.runeslop.sim.PathResult;
import io.github.willthehuman.runeslop.sim.Pathfinder;
import io.github.willthehuman.runeslop.sim.ResourceLocator;
import io.github.willthehuman.runeslop.sim.ResourceTarget;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.NPC;
import net.runelite.api.ObjectComposition;
import net.runelite.api.Point;
import net.runelite.api.Scene;
import net.runelite.api.Tile;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ObjectID;

/**
 * Client-thread-only index of the real Draynor resources used by simulated activities.
 */
@Slf4j
public class SceneResourceTracker implements ResourceLocator
{
	private static final Set<Integer> WILLOW_IDS = new HashSet<>(Arrays.asList(
		ObjectID.WILLOWTREE, ObjectID.WILLOW_TREE2, ObjectID.WILLOW_TREE3, ObjectID.WILLOW_TREE4));
	private static final Set<Integer> BANK_IDS = new HashSet<>(Arrays.asList(
		ObjectID.BANKBOOTH, ObjectID.BANKBOOTH_MULTI, ObjectID.BANKBOOTH_END_LEFT,
		ObjectID.BANKBOOTH_END_RIGHT, ObjectID.BANKBOOTHCLOSED,
		ObjectID.BANKBOOTHCLOSED_END_LEFT, ObjectID.BANKBOOTHCLOSED_END_RIGHT));
	private static final String FISHING_SPOT_NAME = "Fishing spot";

	private final Client client;
	private final CollisionMap collision;
	private final Pathfinder pathfinder;
	private final Map<ActivityType, Map<Long, Set<WorldPoint>>> objects = new EnumMap<>(ActivityType.class);
	private final Set<NPC> fishingSpots = Collections.newSetFromMap(new IdentityHashMap<>());
	private boolean seeded;

	public SceneResourceTracker(Client client, CollisionMap collision, Pathfinder pathfinder)
	{
		this.client = client;
		this.collision = collision;
		this.pathfinder = pathfinder;
		objects.put(ActivityType.WOODCUT, new HashMap<>());
		objects.put(ActivityType.BANK_STAND, new HashMap<>());
	}

	public void seed()
	{
		if (seeded)
		{
			return;
		}
		clear();
		if (client == null)
		{
			return;
		}
		WorldView worldView = client.getTopLevelWorldView();
		Scene scene = worldView == null ? null : worldView.getScene();
		Tile[][][] tiles = scene == null ? null : scene.getTiles();
		if (tiles != null)
		{
			for (Tile[][] plane : tiles)
			{
				if (plane == null)
				{
					continue;
				}
				for (Tile[] column : plane)
				{
					if (column == null)
					{
						continue;
					}
					for (Tile tile : column)
					{
						if (tile == null || tile.getGameObjects() == null)
						{
							continue;
						}
						for (GameObject object : tile.getGameObjects())
						{
							addObject(object);
						}
					}
				}
			}
		}
		for (NPC npc : client.getNpcs())
		{
			addNpc(npc);
		}
		seeded = true;
	}

	public void clear()
	{
		for (Map<Long, Set<WorldPoint>> tracked : objects.values())
		{
			tracked.clear();
		}
		fishingSpots.clear();
		seeded = false;
	}

	public void addObject(GameObject object)
	{
		if (object == null)
		{
			return;
		}
		try
		{
			ActivityType activity = classifyObject(object.getId());
			if (activity == null)
			{
				return;
			}
			Set<WorldPoint> footprint = footprint(object);
			if (footprint.stream().anyMatch(DraynorLocation::isInZone))
			{
				objects.get(activity).put(object.getHash(), footprint);
			}
		}
		catch (RuntimeException ex)
		{
			log.debug("Unable to index scene object {}", object.getId(), ex);
		}
	}

	public void removeObject(GameObject object)
	{
		if (object == null)
		{
			return;
		}
		for (Map<Long, Set<WorldPoint>> tracked : objects.values())
		{
			tracked.remove(object.getHash());
		}
	}

	public void addNpc(NPC npc)
	{
		if (isFishingSpot(npc) && DraynorLocation.isInZone(npc.getWorldLocation()))
		{
			fishingSpots.add(npc);
		}
	}

	private static boolean isFishingSpot(NPC npc)
	{
		String name = npc == null ? null : npc.getName();
		return name != null && name.contains(FISHING_SPOT_NAME);
	}

	public void removeNpc(NPC npc)
	{
		fishingSpots.remove(npc);
	}

	public void changeNpc(NPC npc)
	{
		removeNpc(npc);
		addNpc(npc);
	}

	@Override
	public ResourceTarget locate(ActivityType activity, WorldPoint anchor, WorldPoint actorPosition)
	{
		return locate(activity, anchor, actorPosition, -1);
	}

	@Override
	public ResourceTarget locate(ActivityType activity, WorldPoint anchor, WorldPoint actorPosition,
		int placementIndex)
	{
		if (activity == null || anchor == null || actorPosition == null)
		{
			return null;
		}
		List<Set<WorldPoint>> footprints = new ArrayList<>();
		if (activity == ActivityType.FISH)
		{
			for (NPC npc : fishingSpots)
			{
				WorldPoint location = npc.getWorldLocation();
				if (DraynorLocation.isInZone(location))
				{
					footprints.add(Collections.singleton(location));
				}
			}
		}
		else
		{
			Map<Long, Set<WorldPoint>> tracked = objects.get(activity);
			if (tracked != null)
			{
				footprints.addAll(tracked.values());
			}
		}
		return selectTarget(footprints, anchor, actorPosition, collision, pathfinder, placementIndex);
	}

	void addFootprint(ActivityType activity, long key, Set<WorldPoint> footprint)
	{
		objects.computeIfAbsent(activity, ignored -> new HashMap<>()).put(key, new HashSet<>(footprint));
	}

	static ResourceTarget selectTarget(List<Set<WorldPoint>> footprints, WorldPoint anchor,
		WorldPoint actorPosition, CollisionMap collision, Pathfinder pathfinder)
	{
		return selectTarget(footprints, anchor, actorPosition, collision, pathfinder, -1);
	}

	static ResourceTarget selectTarget(List<Set<WorldPoint>> footprints, WorldPoint anchor,
		WorldPoint actorPosition, CollisionMap collision, Pathfinder pathfinder, int placementIndex)
	{
		if (collision == null || pathfinder == null)
		{
			return null;
		}
		List<FootprintOrder> ordered = new ArrayList<>(footprints.size());
		for (Set<WorldPoint> footprint : footprints)
		{
			ordered.add(new FootprintOrder(footprint, distanceTo(footprint, anchor),
				minimumX(footprint), minimumY(footprint)));
		}
		ordered.sort(Comparator.comparingInt((FootprintOrder order) -> order.anchorDistance)
			.thenComparingInt(order -> order.minX)
			.thenComparingInt(order -> order.minY));

		for (FootprintOrder order : ordered)
		{
			Set<WorldPoint> footprint = order.footprint;
			List<WorldPoint> candidates = border(footprint);
			ResourceTarget best = null;
			int bestLength = Integer.MAX_VALUE;
			List<ResourceTarget> reachable = new ArrayList<>();
			for (WorldPoint candidate : candidates)
			{
				if (!collision.isStandable(candidate))
				{
					continue;
				}
				int lower = Math.max(Math.abs(candidate.getX() - actorPosition.getX()),
					Math.abs(candidate.getY() - actorPosition.getY()));
				if (best != null && lower > bestLength)
				{
					continue;
				}
				PathResult route = pathfinder.findPath(actorPosition, candidate);
				if (!route.isFound())
				{
					continue;
				}
				ResourceTarget target = new ResourceTarget(candidate, closest(footprint, candidate));
				reachable.add(target);
				if (best == null || route.getPath().size() < bestLength)
				{
					bestLength = route.getPath().size();
					best = target;
				}
			}
			if (!reachable.isEmpty())
			{
				return placementIndex < 0 ? best
					: reachable.get(Math.floorMod(placementIndex, reachable.size()));
			}
		}
		return null;
	}

	ActivityType classifyObject(int id)
	{
		ActivityType direct = classifyKnownObjectId(id);
		if (direct != null || client == null)
		{
			return direct;
		}
		ObjectComposition definition = client.getObjectDefinition(id);
		int[] transforms = definition == null ? null : definition.getImpostorIds();
		if (transforms != null)
		{
			for (int transformId : transforms)
			{
				ActivityType transformed = classifyKnownObjectId(transformId);
				if (transformed != null)
				{
					return transformed;
				}
			}
		}
		return null;
	}

	private static ActivityType classifyKnownObjectId(int id)
	{
		if (WILLOW_IDS.contains(id))
		{
			return ActivityType.WOODCUT;
		}
		if (BANK_IDS.contains(id))
		{
			return ActivityType.BANK_STAND;
		}
		return null;
	}

	private static Set<WorldPoint> footprint(GameObject object)
	{
		Set<WorldPoint> tiles = new HashSet<>();
		WorldView worldView = object.getWorldView();
		Point min = object.getSceneMinLocation();
		Point max = object.getSceneMaxLocation();
		if (worldView != null && min != null && max != null)
		{
			for (int x = min.getX(); x <= max.getX(); x++)
			{
				for (int y = min.getY(); y <= max.getY(); y++)
				{
					tiles.add(new WorldPoint(worldView.getBaseX() + x, worldView.getBaseY() + y, object.getPlane()));
				}
			}
		}
		if (tiles.isEmpty() && object.getWorldLocation() != null)
		{
			tiles.add(object.getWorldLocation());
		}
		return tiles;
	}

	private static List<WorldPoint> border(Set<WorldPoint> footprint)
	{
		Set<WorldPoint> border = new HashSet<>();
		for (WorldPoint tile : footprint)
		{
			for (int dx = -1; dx <= 1; dx++)
			{
				for (int dy = -1; dy <= 1; dy++)
				{
					if (dx != 0 || dy != 0)
					{
						WorldPoint candidate = new WorldPoint(tile.getX() + dx, tile.getY() + dy, tile.getPlane());
						if (!footprint.contains(candidate))
						{
							border.add(candidate);
						}
					}
				}
			}
		}
		List<WorldPoint> ordered = new ArrayList<>(border);
		ordered.sort(Comparator.comparingInt(WorldPoint::getX).thenComparingInt(WorldPoint::getY));
		return ordered;
	}

	private static WorldPoint closest(Set<WorldPoint> points, WorldPoint target)
	{
		return points.stream().min(Comparator.comparingInt((WorldPoint point) -> point.distanceTo2D(target))
			.thenComparingInt(WorldPoint::getX).thenComparingInt(WorldPoint::getY)).orElse(target);
	}

	private static int distanceTo(Set<WorldPoint> points, WorldPoint target)
	{
		return points.stream().mapToInt(point -> point.distanceTo2D(target)).min().orElse(Integer.MAX_VALUE);
	}

	private static int minimumX(Set<WorldPoint> points)
	{
		return points.stream().mapToInt(WorldPoint::getX).min().orElse(Integer.MAX_VALUE);
	}

	private static int minimumY(Set<WorldPoint> points)
	{
		return points.stream().mapToInt(WorldPoint::getY).min().orElse(Integer.MAX_VALUE);
	}

	private static final class FootprintOrder
	{
		private final Set<WorldPoint> footprint;
		private final int anchorDistance;
		private final int minX;
		private final int minY;

		private FootprintOrder(Set<WorldPoint> footprint, int anchorDistance, int minX, int minY)
		{
			this.footprint = footprint;
			this.anchorDistance = anchorDistance;
			this.minX = minX;
			this.minY = minY;
		}
	}

}
