package io.github.willthehuman.runeslop.render;

import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.AgentProfile;
import io.github.willthehuman.runeslop.sim.AgentRecord;
import io.github.willthehuman.runeslop.sim.AppearancePreset;
import io.github.willthehuman.runeslop.sim.DraynorLocation;
import io.github.willthehuman.runeslop.sim.FishingMethod;
import io.github.willthehuman.runeslop.sim.PathResult;
import io.github.willthehuman.runeslop.sim.Pathfinder;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.runelite.api.ModelData;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.NpcID;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PuppetManagerTest
{
	@Test
	public void returnsEveryAgentOnAStackedTileInCastOrder()
	{
		SimAgent first = agent("First", DraynorLocation.VILLAGE_SQUARE, AppearancePreset.MAN);
		SimAgent second = agent("Second", DraynorLocation.VILLAGE_SQUARE, AppearancePreset.WOMAN);

		List<SimAgent> stacked = PuppetManager.agentsOnTiles(Arrays.asList(first, second),
			Collections.singleton(DraynorLocation.VILLAGE_SQUARE.getPoint()));

		assertEquals(Arrays.asList(first, second), stacked);
	}

	@Test
	public void keepsBaseAppearanceWhileSelectingWornToolsAndHumanAnimations()
	{
		SimAgent woodcutter = agent("Woodcutter", DraynorLocation.WILLOW_NORTH, AppearancePreset.MAN_3);
		woodcutter.enqueue(SimAction.activity(ActivityType.WOODCUT, DraynorLocation.WILLOW_NORTH, 20), 8);
		woodcutter.tick();
		assertEquals(NpcID.MAN3, PuppetManager.baseNpcId(woodcutter));
		assertEquals(ToolModelSpec.STEEL_AXE, PuppetManager.toolFor(woodcutter));
		assertEquals(AnimationID.HUMAN_WOODCUTTING_STEEL_AXE, PuppetManager.animationFor(woodcutter));

		SimAgent fisher = agent("Fisher", DraynorLocation.FISHING_NORTH, AppearancePreset.WOMAN_2);
		fisher.enqueue(SimAction.fish(DraynorLocation.FISHING_NORTH, 20, FishingMethod.ROD), 8);
		fisher.tick();
		assertEquals(NpcID.WOMAN2, PuppetManager.baseNpcId(fisher));
		assertEquals(ToolModelSpec.FISHING_ROD, PuppetManager.toolFor(fisher));
		assertEquals(AnimationID.HUMAN_FISHING_CASTING, PuppetManager.animationFor(fisher));

		SimAgent netFisher = agent("NetFisher", DraynorLocation.FISHING_SOUTH, AppearancePreset.MAN);
		netFisher.enqueue(SimAction.fish(DraynorLocation.FISHING_SOUTH, 20, FishingMethod.NET), 8);
		netFisher.tick();
		assertEquals(NpcID.MAN, PuppetManager.baseNpcId(netFisher));
		assertEquals(ToolModelSpec.SMALL_NET, PuppetManager.toolFor(netFisher));
		assertEquals(AnimationID.HUMAN_SMALLNET, PuppetManager.animationFor(netFisher));
	}

	@Test
	public void mapsGenderSpecificWornModelsAndOffsets()
	{
		assertEquals(510, ToolModelSpec.STEEL_AXE.modelId(AppearancePreset.BodyType.MALE));
		assertEquals(510, ToolModelSpec.STEEL_AXE.modelId(AppearancePreset.BodyType.FEMALE));
		assertEquals(6, ToolModelSpec.STEEL_AXE.yOffset(AppearancePreset.BodyType.FEMALE));
		assertEquals(562, ToolModelSpec.FISHING_ROD.modelId(AppearancePreset.BodyType.MALE));
		assertEquals(42643, ToolModelSpec.FISHING_ROD.modelId(AppearancePreset.BodyType.FEMALE));
		assertEquals(551, ToolModelSpec.SMALL_NET.modelId(AppearancePreset.BodyType.MALE));
		assertEquals(6, ToolModelSpec.SMALL_NET.yOffset(AppearancePreset.BodyType.FEMALE));
		assertEquals(AppearancePreset.BodyType.FEMALE, AppearancePreset.WOMAN_3.getBodyType());
		assertEquals(AppearancePreset.BodyType.MALE, AppearancePreset.BANKER_1.getBodyType());
	}

	@Test
	public void rejectsStaleRawModelFingerprints()
	{
		assertTrue(ToolModelSpec.STEEL_AXE.isCompatible(modelData(27, 40)));
		assertFalse(ToolModelSpec.STEEL_AXE.isCompatible(modelData(28, 40)));
		assertTrue(ToolModelSpec.FISHING_ROD.isCompatible(modelData(45, 82)));
		assertFalse(ToolModelSpec.SMALL_NET.isCompatible(null));
	}

	@Test
	public void walksOnlyWhenNavigationActuallyAdvances()
	{
		SimAgent moving = agent("Moving", DraynorLocation.VILLAGE_SQUARE, AppearancePreset.MAN);
		moving.setPathfinder(new StraightPathfinder());
		moving.enqueue(SimAction.navigate(DraynorLocation.MARKET), 8);

		moving.tick();
		assertEquals(AnimationID.HUMAN_WALK_F, PuppetManager.animationFor(moving));
		moving.tick();
		assertEquals("the final interpolated step must still walk", AnimationID.HUMAN_WALK_F,
			PuppetManager.animationFor(moving));
		moving.tick();
		assertEquals(AnimationID.HUMAN_READY, PuppetManager.animationFor(moving));

		SimAgent waiting = agent("Waiting", DraynorLocation.VILLAGE_SQUARE, AppearancePreset.MAN);
		waiting.setPathfinder(new WaitingPathfinder());
		waiting.enqueue(SimAction.navigate(DraynorLocation.MARKET), 8);
		waiting.tick();
		assertEquals(AnimationID.HUMAN_READY, PuppetManager.animationFor(waiting));
	}

	private static ModelData modelData(int vertices, int faces)
	{
		return (ModelData) Proxy.newProxyInstance(ModelData.class.getClassLoader(),
			new Class<?>[]{ModelData.class}, (proxy, method, args) ->
			{
				if ("getVerticesCount".equals(method.getName()))
				{
					return vertices;
				}
				if ("getFaceCount".equals(method.getName()))
				{
					return faces;
				}
				throw new UnsupportedOperationException(method.getName());
			});
	}

	private static SimAgent agent(String name, DraynorLocation home, AppearancePreset appearance)
	{
		AgentProfile profile = new AgentProfile(UUID.nameUUIDFromBytes(name.getBytes()), name, "calm", "idle",
			appearance, .5, .5, .5, .5);
		return new SimAgent(new AgentRecord(profile, home));
	}

	private static class StraightPathfinder implements Pathfinder
	{
		@Override
		public PathResult findPath(WorldPoint from, WorldPoint to)
		{
			return PathResult.found(path(from, to));
		}

		@Override
		public PathResult findPathNear(WorldPoint from, WorldPoint to)
		{
			return findPath(from, to);
		}

		@Override
		public WorldPoint nearestStandable(WorldPoint origin)
		{
			return origin;
		}

		@Override
		public List<WorldPoint> path(WorldPoint from, WorldPoint to)
		{
			List<WorldPoint> result = new java.util.ArrayList<>();
			WorldPoint cursor = from;
			while (!cursor.equals(to))
			{
				cursor = new WorldPoint(cursor.getX() + Integer.compare(to.getX(), cursor.getX()),
					cursor.getY() + Integer.compare(to.getY(), cursor.getY()), to.getPlane());
				result.add(cursor);
			}
			return result;
		}
	}

	private static final class WaitingPathfinder extends StraightPathfinder
	{
		@Override
		public boolean canStep(WorldPoint from, WorldPoint to)
		{
			return false;
		}
	}
}
