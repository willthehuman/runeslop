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
		agent.setPathfinder(new OpenPathfinder());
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
	public void snapsSpawnOffABlockedTileBeforeActing()
	{
		// A fishing home's authored point sits on the water; the puppet must never spawn there.
		AgentProfile profile = new AgentProfile(UUID.randomUUID(), "Fisher", "patient", "fish",
			AppearancePreset.MAN, .5, .5, .5, .5);
		SimAgent agent = new SimAgent(new AgentRecord(profile, DraynorLocation.FISHING_NORTH));
		WorldPoint water = DraynorLocation.FISHING_NORTH.getPoint();
		WorldPoint shore = new WorldPoint(water.getX(), water.getY() + 1, 0);
		agent.setPathfinder(new SnappingPathfinder(water, shore));

		// Idle agent (no queued action) must still be reconciled off the blocked tile.
		agent.tick();

		assertEquals(shore, agent.getPosition());
		assertEquals(shore, agent.getPreviousPosition());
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
		agent.setPathfinder(new OpenPathfinder());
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
			@Override public WorldPoint nearestStandable(WorldPoint origin) { return null; }
			@Override public java.util.List<WorldPoint> path(WorldPoint from, WorldPoint to) { return Collections.emptyList(); }
		});
		WorldPoint start = agent.getPosition();
		agent.enqueue(SimAction.navigate(DraynorLocation.BANK_NORTH), 8);

		agent.tick();

		assertEquals(start, agent.getPosition());
		assertEquals(DraynorLocation.VILLAGE_SQUARE, agent.getLocation());
		assertEquals(null, agent.getCurrentAction());
	}

	@Test
	public void navigationWithoutCollisionDataNeverFallsBackToStraightLine()
	{
		SimAgent agent = agent("NoMap", DraynorLocation.VILLAGE_SQUARE);
		WorldPoint start = agent.getPosition();
		agent.enqueue(SimAction.navigate(DraynorLocation.MARKET), 8);

		agent.tick();

		assertEquals(start, agent.getPosition());
		assertEquals(DraynorLocation.VILLAGE_SQUARE, agent.getLocation());
		assertEquals(null, agent.getCurrentAction());
	}

	@Test
	public void invalidatedNavigationStepIsReplannedWithoutEnteringBlockedTile()
	{
		SimAgent agent = agent("Walker", DraynorLocation.VILLAGE_SQUARE);
		MutablePathfinder pathfinder = new MutablePathfinder();
		agent.setPathfinder(pathfinder);
		agent.enqueue(SimAction.navigate(DraynorLocation.MARKET), 8);

		agent.tick();
		WorldPoint safePosition = agent.getPosition();
		pathfinder.block(DraynorLocation.MARKET.getPoint());
		agent.tick();

		assertEquals(safePosition, agent.getPosition());
		assertEquals(DraynorLocation.VILLAGE_SQUARE, agent.getLocation());
		assertEquals(null, agent.getCurrentAction());
	}

	@Test
	public void unsteppableNavigationAbortsToIdleInsteadOfFreezing()
	{
		SimAgent agent = agent("Wedged", DraynorLocation.VILLAGE_SQUARE);
		WorldPoint start = agent.getPosition();
		// Paths resolve but no step is ever takeable (e.g. wedged tile with no escape). The agent
		// must abort to idle rather than loop forever on a stuck movement queue.
		agent.setPathfinder(new StuckPathfinder());
		agent.enqueue(SimAction.navigate(DraynorLocation.MARKET), 8);

		for (int i = 0; i < 5; i++)
		{
			agent.tick();
		}

		assertEquals(start, agent.getPosition());
		assertEquals(DraynorLocation.VILLAGE_SQUARE, agent.getLocation());
		assertEquals(null, agent.getCurrentAction());
	}

	@Test
	public void invalidatedFollowStepDoesNotMove()
	{
		SimAgent agent = agent("Follower", DraynorLocation.VILLAGE_SQUARE);
		MutablePathfinder pathfinder = new MutablePathfinder();
		agent.setPathfinder(pathfinder);
		WorldPoint player = new WorldPoint(3086, 3248, 0);
		agent.enqueueFirst(SimAction.follow(200), 8);

		agent.tick(player);
		WorldPoint safePosition = agent.getPosition();
		pathfinder.block(new WorldPoint(3084, 3248, 0));
		agent.tick(player);

		assertEquals(safePosition, agent.getPosition());
		assertFalse(agent.getPosition().equals(pathfinder.blocked));
	}

	private static SimAgent agent(String name, DraynorLocation home)
	{
		AgentProfile profile = new AgentProfile(UUID.nameUUIDFromBytes(name.getBytes()), name, "patient", "wander",
			AppearancePreset.MAN, .5, .5, .5, .5);
		return new SimAgent(new AgentRecord(profile, home));
	}

	private static class OpenPathfinder implements Pathfinder
	{
		@Override
		public PathResult findPath(WorldPoint from, WorldPoint to)
		{
			return PathResult.found(straightPath(from, to));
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
		public java.util.List<WorldPoint> path(WorldPoint from, WorldPoint to)
		{
			return straightPath(from, to);
		}

		private static java.util.List<WorldPoint> straightPath(WorldPoint from, WorldPoint to)
		{
			java.util.List<WorldPoint> result = new java.util.ArrayList<>();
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

	/** Treats one tile as blocked and snaps it to a designated standable tile. */
	private static final class SnappingPathfinder extends OpenPathfinder
	{
		private final WorldPoint blocked;
		private final WorldPoint snapped;

		private SnappingPathfinder(WorldPoint blocked, WorldPoint snapped)
		{
			this.blocked = blocked;
			this.snapped = snapped;
		}

		@Override
		public PathResult findPath(WorldPoint from, WorldPoint to)
		{
			if (blocked.equals(from) || blocked.equals(to))
			{
				return PathResult.unreachable();
			}
			return super.findPath(from, to);
		}

		@Override
		public PathResult findPathNear(WorldPoint from, WorldPoint to)
		{
			return findPath(from, to);
		}

		@Override
		public WorldPoint nearestStandable(WorldPoint origin)
		{
			return blocked.equals(origin) ? snapped : origin;
		}
	}

	private static final class StuckPathfinder extends OpenPathfinder
	{
		@Override
		public boolean canStep(WorldPoint from, WorldPoint to)
		{
			return false;
		}
	}

	private static final class MutablePathfinder extends OpenPathfinder
	{
		private WorldPoint blocked;

		private void block(WorldPoint tile)
		{
			blocked = tile;
		}

		@Override
		public PathResult findPath(WorldPoint from, WorldPoint to)
		{
			return blocked != null && blocked.equals(to) ? PathResult.unreachable() : super.findPath(from, to);
		}

		@Override
		public PathResult findPathNear(WorldPoint from, WorldPoint to)
		{
			return findPath(from, to);
		}

		@Override
		public boolean canStep(WorldPoint from, WorldPoint to)
		{
			return (blocked == null || !blocked.equals(to)) && super.canStep(from, to);
		}
	}
}
