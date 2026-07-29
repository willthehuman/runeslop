package io.github.willthehuman.runeslop.world;

import io.github.willthehuman.runeslop.sim.CollisionMap;
import java.lang.reflect.Proxy;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ClientCollisionMapTest
{
	private static final int BASE_X = 3000;
	private static final int BASE_Y = 3200;

	@Test
	public void missingWorldViewIsOutOfBounds()
	{
		Client client = proxy(Client.class, (method, args) -> defaultValue(method.getReturnType()));
		assertEquals(CollisionMap.OUT_OF_BOUNDS,
			new ClientCollisionMap(client).flagsAt(new WorldPoint(BASE_X, BASE_Y, 0)));
	}

	@Test
	public void planeOutsideCollisionMapsIsOutOfBounds()
	{
		ClientCollisionMap map = mapWith(new int[][]{{0}});
		assertEquals(CollisionMap.OUT_OF_BOUNDS, map.flagsAt(new WorldPoint(BASE_X, BASE_Y, 1)));
		assertEquals(CollisionMap.OUT_OF_BOUNDS, map.flagsAt(BASE_X, BASE_Y, -1));
	}

	@Test
	public void sceneCoordinatesOutsideFlagsAreOutOfBounds()
	{
		ClientCollisionMap map = mapWith(new int[2][2]);
		assertEquals(CollisionMap.OUT_OF_BOUNDS, map.flagsAt(BASE_X - 1, BASE_Y, 0));
		assertEquals(CollisionMap.OUT_OF_BOUNDS, map.flagsAt(BASE_X, BASE_Y + 2, 0));
	}

	@Test
	public void nullInnerFlagRowIsOutOfBoundsNotNpe()
	{
		int[][] flags = new int[2][];
		flags[0] = new int[]{7};
		ClientCollisionMap map = mapWith(flags);
		assertEquals(CollisionMap.OUT_OF_BOUNDS, map.flagsAt(BASE_X + 1, BASE_Y, 0));
	}

	@Test
	public void happyPathReturnsLiveFlagsFromBothOverloads()
	{
		int[][] flags = new int[1][];
		flags[0] = new int[]{42};
		ClientCollisionMap map = mapWith(flags);
		assertEquals(42, map.flagsAt(new WorldPoint(BASE_X, BASE_Y, 0)));
		assertEquals(42, map.flagsAt(BASE_X, BASE_Y, 0));
	}

	private static ClientCollisionMap mapWith(int[][] planeZeroFlags)
	{
		CollisionData data = proxy(CollisionData.class, (method, args) -> "getFlags".equals(method.getName())
			? planeZeroFlags : defaultValue(method.getReturnType()));
		WorldView worldView = proxy(WorldView.class, (method, args) ->
		{
			switch (method.getName())
			{
				case "getCollisionMaps": return new CollisionData[]{data};
				case "getBaseX": return BASE_X;
				case "getBaseY": return BASE_Y;
				default: return defaultValue(method.getReturnType());
			}
		});
		Client client = proxy(Client.class, (method, args) -> "getTopLevelWorldView".equals(method.getName())
			? worldView : defaultValue(method.getReturnType()));
		return new ClientCollisionMap(client);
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

	private interface Answer
	{
		Object answer(java.lang.reflect.Method method, Object[] arguments);
	}
}
