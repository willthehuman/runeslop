package io.github.willthehuman.runeslop.sim;

import java.util.Collections;
import java.util.UUID;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SimAgentResourceTest
{
	@Test
	public void groundsDirectResourceActivityBeforeStartingIt()
	{
		AgentProfile profile = new AgentProfile(UUID.randomUUID(), "Tester", "patient", "fish",
			AppearancePreset.MAN, .5, .5, .5, .5);
		SimAgent agent = new SimAgent(new AgentRecord(profile, DraynorLocation.FISHING_NORTH));
		WorldPoint stand = new WorldPoint(3089, 3228, 0);
		WorldPoint face = new WorldPoint(3089, 3227, 0);
		agent.setResourceLocator((activity, anchor, actor) -> new ResourceTarget(stand, face));
		agent.enqueue(SimAction.activity(ActivityType.FISH, DraynorLocation.FISHING_NORTH, 20), 8);

		agent.tick();
		assertEquals(ActivityType.NAVIGATE, agent.getCurrentAction().getType());
		while (!stand.equals(agent.getPosition()))
		{
			agent.tick();
		}
		agent.tick();

		assertEquals(ActivityType.FISH, agent.getCurrentAction().getType());
		assertEquals(face, agent.getActivityFacing());
	}

	@Test
	public void excludesConversationSpeechFromSavedSchedule()
	{
		AgentProfile profile = new AgentProfile(UUID.randomUUID(), "Tester", "patient", "bank",
			AppearancePreset.MAN, .5, .5, .5, .5);
		SimAgent agent = new SimAgent(new AgentRecord(profile, DraynorLocation.BANK_NORTH));
		agent.enqueue(SimAction.conversationSpeak("hello", "Other", 9), 8);

		assertFalse(agent.snapshotSchedule().stream().anyMatch(SimAction::isConversationAction));
	}

	@Test
	public void followsWithoutSteppingOntoThePlayer()
	{
		AgentProfile profile = new AgentProfile(UUID.randomUUID(), "Follower", "friendly", "wander",
			AppearancePreset.MAN, .8, .5, .5, .8);
		SimAgent agent = new SimAgent(new AgentRecord(profile, DraynorLocation.VILLAGE_SQUARE));
		WorldPoint player = new WorldPoint(3088, 3248, 0);
		agent.enqueueFirst(SimAction.follow(200), 8);

		for (int i = 0; i < 12; i++)
		{
			agent.tick(player);
		}

		assertEquals(2, agent.getPosition().distanceTo2D(player));
		assertFalse(agent.getPosition().equals(player));
	}

	@Test
	public void unreachableNavigationDoesNotMoveOrClaimArrival()
	{
		AgentProfile profile = new AgentProfile(UUID.randomUUID(), "Blocked", "patient", "bank",
			AppearancePreset.MAN, .5, .5, .5, .5);
		SimAgent agent = new SimAgent(new AgentRecord(profile, DraynorLocation.VILLAGE_SQUARE));
		agent.setPathfinder(new Pathfinder()
		{
			@Override public PathResult findPath(WorldPoint from, WorldPoint to) { return PathResult.unreachable(); }
			@Override public PathResult findPathNear(WorldPoint from, WorldPoint to) { return PathResult.unreachable(); }
			@Override public java.util.List<WorldPoint> path(WorldPoint from, WorldPoint to) { return Collections.emptyList(); }
		});
		WorldPoint start = agent.getPosition();
		agent.enqueue(SimAction.navigate(DraynorLocation.BANK_NORTH), 8);

		agent.tick();

		assertEquals(start, agent.getPosition());
		assertEquals(DraynorLocation.VILLAGE_SQUARE, agent.getLocation());
		assertEquals(null, agent.getCurrentAction());
	}
}
