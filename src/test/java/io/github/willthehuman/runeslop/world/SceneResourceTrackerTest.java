package io.github.willthehuman.runeslop.world;

import io.github.willthehuman.runeslop.sim.CollisionMap;
import io.github.willthehuman.runeslop.sim.GridPathfinder;
import io.github.willthehuman.runeslop.sim.ResourceTarget;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.lang.reflect.Proxy;
import net.runelite.api.Client;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.GameObject;
import net.runelite.api.NPC;
import net.runelite.api.ObjectComposition;
import net.runelite.api.Point;
import net.runelite.api.Scene;
import net.runelite.api.Tile;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ObjectID;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SceneResourceTrackerTest
{
	@Test
	public void classifiesDeclaredTransformsWithoutResolvingImpostorState()
	{
		ObjectComposition definition = proxy(ObjectComposition.class, (method, args) ->
		{
			if ("getImpostorIds".equals(method.getName())) return new int[]{ObjectID.WILLOWTREE};
			if ("getImpostor".equals(method.getName())) throw new AssertionError("must not resolve live var state");
			return defaultValue(method.getReturnType());
		});
		Client client = proxy(Client.class, (method, args) -> "getObjectDefinition".equals(method.getName())
			? definition : defaultValue(method.getReturnType()));
		FakeCollisionMap collision = new FakeCollisionMap();
		SceneResourceTracker tracker = new SceneResourceTracker(client, collision, new GridPathfinder(collision));

		assertEquals(io.github.willthehuman.runeslop.sim.ActivityType.WOODCUT, tracker.classifyObject(999));
	}

	@Test
	public void seedsResourcesAlreadyPresentInScene()
	{
		FakeCollisionMap collision = new FakeCollisionMap();
		WorldView[] worldView = new WorldView[1];
		GameObject willow = proxy(GameObject.class, (method, args) ->
		{
			switch (method.getName())
			{
				case "getId": return ObjectID.WILLOWTREE;
				case "getHash": return 7L;
				case "getPlane": return 0;
				case "getWorldView": return worldView[0];
				case "getSceneMinLocation": return new Point(10, 10);
				case "getSceneMaxLocation": return new Point(10, 10);
				default: return defaultValue(method.getReturnType());
			}
		});
		Tile tile = proxy(Tile.class, (method, args) -> "getGameObjects".equals(method.getName())
			? new GameObject[]{willow} : defaultValue(method.getReturnType()));
		Tile[][][] tiles = new Tile[1][1][1];
		tiles[0][0][0] = tile;
		Scene scene = proxy(Scene.class, (method, args) -> "getTiles".equals(method.getName())
			? tiles : defaultValue(method.getReturnType()));
		worldView[0] = proxy(WorldView.class, (method, args) ->
		{
			if ("getScene".equals(method.getName())) return scene;
			if ("getBaseX".equals(method.getName())) return 3080;
			if ("getBaseY".equals(method.getName())) return 3220;
			return defaultValue(method.getReturnType());
		});
		Client client = proxy(Client.class, (method, args) ->
		{
			if ("getTopLevelWorldView".equals(method.getName())) return worldView[0];
			if ("getNpcs".equals(method.getName())) return Collections.emptyList();
			return defaultValue(method.getReturnType());
		});
		SceneResourceTracker tracker = new SceneResourceTracker(client, collision, new GridPathfinder(collision));

		tracker.seed();
		ResourceTarget target = tracker.locate(io.github.willthehuman.runeslop.sim.ActivityType.WOODCUT,
			point(3090, 3230), point(3085, 3230));

		assertNotNull(target);
		assertEquals(point(3090, 3230), target.getFace());
	}

	@Test
	public void selectsReachableBorderOfFullFootprint()
	{
		FakeCollisionMap collision = new FakeCollisionMap();
		GridPathfinder pathfinder = new GridPathfinder(collision);
		Set<WorldPoint> booth = set(point(3094, 3244), point(3094, 3245));

		ResourceTarget target = SceneResourceTracker.selectTarget(Collections.singletonList(booth),
			point(3092, 3245), point(3090, 3245), collision, pathfinder);

		assertNotNull(target);
		assertFalse(booth.contains(target.getStand()));
		assertTrue(target.getStand().distanceTo2D(target.getFace()) <= 1);
		assertTrue(booth.contains(target.getFace()));
	}

	@Test
	public void skipsBlockedNearestResource()
	{
		FakeCollisionMap collision = new FakeCollisionMap();
		Set<WorldPoint> nearest = Collections.singleton(point(3090, 3230));
		for (int dx = -1; dx <= 1; dx++)
		{
			for (int dy = -1; dy <= 1; dy++)
			{
				if (dx != 0 || dy != 0)
				{
					collision.block(3090 + dx, 3230 + dy);
				}
			}
		}
		Set<WorldPoint> reachable = Collections.singleton(point(3095, 3230));
		ResourceTarget target = SceneResourceTracker.selectTarget(Arrays.asList(nearest, reachable),
			point(3090, 3230), point(3085, 3230), collision, new GridPathfinder(collision));

		assertNotNull(target);
		assertEquals(point(3095, 3230), target.getFace());
	}

	@Test
	public void returnsNullWhenCollisionIsUnavailable()
	{
		CollisionMap unavailable = tile -> CollisionMap.OUT_OF_BOUNDS;
		assertNull(SceneResourceTracker.selectTarget(
			Collections.singletonList(Collections.singleton(point(3090, 3230))),
			point(3090, 3230), point(3085, 3230), unavailable, new GridPathfinder(unavailable)));
	}

	@Test
	public void distributesAgentsAcrossReachableStandTiles()
	{
		FakeCollisionMap collision = new FakeCollisionMap();
		GridPathfinder pathfinder = new GridPathfinder(collision);
		Set<WorldPoint> fishingSpot = Collections.singleton(point(3090, 3230));

		ResourceTarget first = SceneResourceTracker.selectTarget(Collections.singletonList(fishingSpot),
			point(3090, 3230), point(3085, 3230), collision, pathfinder, 0);
		ResourceTarget second = SceneResourceTracker.selectTarget(Collections.singletonList(fishingSpot),
			point(3090, 3230), point(3085, 3230), collision, pathfinder, 1);

		assertNotNull(first);
		assertNotNull(second);
		assertNotEquals(first.getStand(), second.getStand());
		assertEquals(first.getFace(), second.getFace());
	}

	@Test
	public void tracksFishingSpotByNameAcrossNpcIdChanges()
	{
		FakeCollisionMap collision = new FakeCollisionMap();
		WorldPoint spotLocation = point(3087, 3227);
		NPC fishingSpot = proxy(NPC.class, (method, args) ->
		{
			switch (method.getName())
			{
				case "getId": return 999_999;
				case "getName": return "Fishing spot";
				case "getWorldLocation": return spotLocation;
				default: return defaultValue(method.getReturnType());
			}
		});
		SceneResourceTracker tracker = new SceneResourceTracker(null, collision, new GridPathfinder(collision));

		tracker.addNpc(fishingSpot);
		ResourceTarget target = tracker.locate(io.github.willthehuman.runeslop.sim.ActivityType.FISH,
			point(3086, 3228), point(3085, 3230), 0);

		assertNotNull(target);
		assertEquals(spotLocation, target.getFace());
		assertNotEquals(spotLocation, target.getStand());
	}

	private static Set<WorldPoint> set(WorldPoint... points)
	{
		return new HashSet<>(Arrays.asList(points));
	}

	private static WorldPoint point(int x, int y)
	{
		return new WorldPoint(x, y, 0);
	}

	private interface Answer
	{
		Object answer(java.lang.reflect.Method method, Object[] arguments);
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, Answer answer)
	{
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
			(instance, method, arguments) -> answer.answer(method, arguments));
	}

	private static Object defaultValue(Class<?> type)
	{
		if (!type.isPrimitive()) return null;
		if (type == boolean.class) return false;
		if (type == byte.class) return (byte) 0;
		if (type == short.class) return (short) 0;
		if (type == int.class) return 0;
		if (type == long.class) return 0L;
		if (type == float.class) return 0f;
		if (type == double.class) return 0d;
		if (type == char.class) return '\0';
		return null;
	}

	private static final class FakeCollisionMap implements CollisionMap
	{
		private final Set<WorldPoint> blocked = new HashSet<>();

		private void block(int x, int y)
		{
			blocked.add(point(x, y));
		}

		@Override
		public int flagsAt(WorldPoint tile)
		{
			if (tile.getX() < 3076 || tile.getX() > 3102 || tile.getY() < 3221 || tile.getY() > 3256)
			{
				return OUT_OF_BOUNDS;
			}
			return blocked.contains(tile) ? CollisionDataFlag.BLOCK_MOVEMENT_FULL : 0;
		}
	}
}
