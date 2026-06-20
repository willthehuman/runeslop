package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SimulationEngineTest
{
	@Test
	public void createsBoundedFallbackSchedules()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20, 7L);
		engine.load(CuratedCast.create(), 3);
		assertEquals(3, engine.getAgents().size());
		for (SimAgent agent : engine.getAgents())
		{
			assertTrue(agent.getQueueSize() > 0);
			assertTrue(agent.getQueueSize() <= 8);
		}
	}

	@Test
	public void restoresPersistedLocationAndSchedule()
	{
		CastState state = CuratedCast.create();
		AgentRecord record = state.getAgents().get(0);
		record.setLastLocation(DraynorLocation.FISHING_SOUTH);
		record.setQueuedActions(java.util.Collections.singletonList(
			SimAction.activity(ActivityType.FISH, DraynorLocation.FISHING_SOUTH, 50)));

		SimulationEngine engine = new SimulationEngine(new RecordingListener(), () -> 8, () -> 6, () -> 20, 11L);
		engine.load(state, 1);
		assertEquals(DraynorLocation.FISHING_SOUTH, engine.getAgents().get(0).getLocation());
		assertEquals(1, engine.getAgents().get(0).getQueueSize());
	}

	@Test
	public void onlyNearbyPersonalityCandidatesAreSelected()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20, 9L);
		engine.load(CuratedCast.create(), 12);
		engine.handleLocalChat("hello SeaShanty2", new WorldPoint(3085, 3228, 0), 12, 2.0, 0, 10_000L);
		assertFalse(listener.social.isEmpty());
		assertTrue(listener.social.size() <= 2);
	}

	@Test
	public void stripsTagsAndBoundsChat()
	{
		assertEquals("hello", SimulationEngine.sanitizeChat("<col=ff0000>hello</col>"));
		String longMessage = new String(new char[220]).replace('\0', 'x');
		assertEquals(180, SimulationEngine.sanitizeChat(longMessage).length());
	}

	private static final class RecordingListener implements SimulationListener
	{
		private final List<SimAgent> social = new ArrayList<>();

		@Override
		public void onSpeech(SimAgent agent, String message)
		{
		}

		@Override
		public void onRoutineNeeded(SimAgent agent)
		{
		}

		@Override
		public void onSocialNeeded(SimAgent agent, String sanitizedPlayerMessage)
		{
			social.add(agent);
		}

		@Override
		public void onAmbientSocialNeeded(SimAgent speaker, SimAgent listener)
		{
		}
	}
}
