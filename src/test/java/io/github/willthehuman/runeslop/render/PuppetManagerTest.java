package io.github.willthehuman.runeslop.render;

import io.github.willthehuman.runeslop.sim.AgentProfile;
import io.github.willthehuman.runeslop.sim.AgentRecord;
import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.AppearancePreset;
import io.github.willthehuman.runeslop.sim.DraynorLocation;
import io.github.willthehuman.runeslop.sim.FishingMethod;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import org.junit.Test;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.NpcID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PuppetManagerTest
{
	@Test
	public void selectsOneStablePuppetPerTile()
	{
		SimAgent first = agent("First", DraynorLocation.VILLAGE_SQUARE);
		SimAgent second = agent("Second", DraynorLocation.VILLAGE_SQUARE);

		Set<UUID> visible = PuppetManager.visibleAgentIds(Arrays.asList(first, second));

		assertEquals(1, visible.size());
		assertTrue(visible.contains(first.getProfile().getId()));
	}

	@Test
	public void mapsActivitiesToToolBearingModelsAndAnimations()
	{
		SimAgent woodcutter = agent("Woodcutter", DraynorLocation.WILLOW_NORTH);
		woodcutter.enqueue(SimAction.activity(ActivityType.WOODCUT, DraynorLocation.WILLOW_NORTH, 20), 8);
		woodcutter.tick();
		assertEquals(NpcID.MISC_LUMBERJACK, PuppetManager.modelNpcId(woodcutter));
		assertEquals(AnimationID.MISC_HUMAN_WOODCUTTING_STEEL_AXE, PuppetManager.animationFor(woodcutter));

		SimAgent fisher = agent("Fisher", DraynorLocation.FISHING_NORTH);
		fisher.enqueue(SimAction.fish(DraynorLocation.FISHING_NORTH, 20, FishingMethod.ROD), 8);
		fisher.tick();
		assertEquals(NpcID.AIDE_TUTOR_FISHING, PuppetManager.modelNpcId(fisher));
		assertEquals(AnimationID.HUMAN_FISHING_CASTING_NPC, PuppetManager.animationFor(fisher));

		SimAgent netFisher = agent("NetFisher", DraynorLocation.FISHING_SOUTH);
		netFisher.enqueue(SimAction.fish(DraynorLocation.FISHING_SOUTH, 20, FishingMethod.NET), 8);
		netFisher.tick();
		assertEquals(NpcID.MISC_FISHERMAN, PuppetManager.modelNpcId(netFisher));
		assertEquals(AnimationID.MISC_FISH_ONSPOT, PuppetManager.animationFor(netFisher));
	}

	private static SimAgent agent(String name, DraynorLocation home)
	{
		AgentProfile profile = new AgentProfile(UUID.nameUUIDFromBytes(name.getBytes()), name, "calm", "idle",
			AppearancePreset.MAN, .5, .5, .5, .5);
		return new SimAgent(new AgentRecord(profile, home));
	}
}
