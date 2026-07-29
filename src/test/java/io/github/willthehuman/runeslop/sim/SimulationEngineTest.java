package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
	public void namedCommandsRouteOnlyToTheNamedAgent()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20, 13L);
		engine.load(CuratedCast.create(), 12);

		engine.handleLocalChat("BaitTaken follow me", new WorldPoint(3086, 3228, 0),
			12, 2.0, 0, 10_000L);

		assertEquals(1, listener.social.size());
		assertEquals("BaitTaken", listener.social.get(0).getProfile().getName());
		assertTrue(listener.directSocial.get(0));
	}

	@Test
	public void explicitStopAlwaysStopsFallbackFollowing()
	{
		SimulationEngine engine = new SimulationEngine(new RecordingListener(), () -> 8, () -> 6, () -> 20, 17L);
		engine.load(CuratedCast.create(), 1);
		SimAgent agent = engine.getAgents().get(0);
		agent.enqueueFirst(SimAction.follow(200), 8);
		assertTrue(agent.isFollowing());

		engine.addFallbackReply(agent, agent.getProfile().getName() + " stop following", true);

		assertFalse(agent.isFollowing());
	}

	@Test
	public void unnamedStopEndsFollowAndAcknowledges()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20, 41L);
		engine.load(CuratedCast.create(), 1);
		SimAgent agent = engine.getAgents().get(0);
		agent.enqueueFirst(SimAction.follow(200), 8);
		assertTrue(agent.isFollowing());

		engine.handleLocalChat("stop following me", agent.getPosition(), 12, 1.0, 0, 10_000L);

		assertFalse(agent.isFollowing());
		assertTrue("stop must not be routed to the social model", listener.social.isEmpty());
		engine.tick();
		assertFalse("an acknowledgement line must be spoken", listener.speech.isEmpty());
	}

	@Test
	public void goBackPhraseEndsFollowAndResumesSchedule()
	{
		SimulationEngine engine = new SimulationEngine(new RecordingListener(), () -> 8, () -> 6, () -> 20, 43L);
		engine.load(CuratedCast.create(), 1);
		SimAgent agent = engine.getAgents().get(0);
		agent.enqueueFirst(SimAction.follow(200), 8);
		assertTrue(agent.isFollowing());

		engine.handleLocalChat("go back to what you were doing", agent.getPosition(), 12, 1.0, 0, 10_000L);

		assertFalse(agent.isFollowing());
		// The acknowledgement sits in front of the pre-follow schedule, which resumes behind it.
		assertTrue(agent.getQueueSize() > 1);
	}

	@Test
	public void unnamedStopStopsEveryFollowingPuppet()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20, 47L);
		engine.load(CuratedCast.create(), 12);
		List<SimAgent> following = engine.getAgents().subList(0, 3);
		for (SimAgent agent : following)
		{
			agent.enqueueFirst(SimAction.follow(200), 8);
			assertTrue(agent.isFollowing());
		}

		engine.handleLocalChat("stop following", new WorldPoint(3085, 3228, 0), 12, 1.0, 0, 10_000L);

		for (SimAgent agent : following)
		{
			assertFalse(agent.isFollowing());
		}
		assertTrue("stop must not be routed to the social model", listener.social.isEmpty());
	}

	@Test
	public void stopWithNoFollowingPuppetsIsOrdinaryChat()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20, 53L);
		engine.load(CuratedCast.create(), 12);

		engine.handleLocalChat("stop following", new WorldPoint(3085, 3228, 0), 12, 2.0, 0, 10_000L);

		// With nobody following, a stop must degrade to ordinary scored chat, never a direct command.
		assertTrue(listener.directSocial.stream().noneMatch(direct -> direct));
	}

	@Test
	public void fallbackAgentsIndependentlyAcceptOrRefuseCommands()
	{
		SimulationEngine engine = new SimulationEngine(new RecordingListener(), () -> 8, () -> 6, () -> 20, 19L);
		engine.load(CuratedCast.create(), 12);
		int accepted = 0;
		for (SimAgent agent : engine.getAgents())
		{
			engine.addFallbackReply(agent, agent.getProfile().getName() + " follow me", true);
			if (agent.isFollowing())
			{
				accepted++;
			}
		}

		assertTrue(accepted > 0);
		assertTrue(accepted < engine.getAgents().size());
	}

	@Test
	public void stripsTagsAndBoundsChat()
	{
		assertEquals("hello", SimulationEngine.sanitizeChat("<col=ff0000>hello</col>"));
		String longMessage = new String(new char[220]).replace('\0', 'x');
		assertEquals(180, SimulationEngine.sanitizeChat(longMessage).length());
	}

	@Test
	public void runsThreeLineConversationWithPacedAlternatingReplies()
	{
		RecordingListener listener = new RecordingListener();
		listener.ambientStatus = SocialRequestStatus.STARTED;
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20,
			() -> 20, () -> 0, () -> 3, System::currentTimeMillis, 21L);
		engine.load(CuratedCast.create(), 2);

		engine.requestAmbientConversation();
		assertEquals(1, listener.ambient.size());
		ConversationTurnRequest opener = listener.ambient.get(0);
		opener.getSpeaker().enqueueConversationFirst(SimAction.conversationSpeak("nice weather",
			opener.getRecipient().getProfile().getName(), opener.getConversationId()), 8);
		engine.tick();
		assertEquals("reply must not be requested in the opener tick", 1, listener.ambient.size());

		engine.tick();
		engine.tick();
		assertEquals("reply must wait at least four ticks", 1, listener.ambient.size());
		for (int i = 0; i < 3 && listener.ambient.size() < 2; i++)
		{
			engine.tick();
		}
		assertEquals(2, listener.ambient.size());
		ConversationTurnRequest reply = listener.ambient.get(1);
		assertEquals(opener.getRecipient(), reply.getSpeaker());
		assertEquals(1, reply.getTranscript().size());
		reply.getSpeaker().enqueueConversationFirst(SimAction.conversationSpeak("could be worse",
			reply.getRecipient().getProfile().getName(), reply.getConversationId()), 8);
		engine.tick();
		for (int i = 0; i < 6 && listener.ambient.size() < 3; i++)
		{
			engine.tick();
		}
		assertEquals(3, listener.ambient.size());
		ConversationTurnRequest finalTurn = listener.ambient.get(2);
		assertNotEquals(reply.getSpeaker(), finalTurn.getSpeaker());
		assertEquals(2, finalTurn.getTranscript().size());
		finalTurn.getSpeaker().enqueueConversationFirst(SimAction.conversationSpeak("true that",
			finalTurn.getRecipient().getProfile().getName(), finalTurn.getConversationId()), 8);
		engine.tick();

		assertFalse(engine.isConversationActive(finalTurn.getConversationId()));
	}

	@Test
	public void unavailableModelProducesOnlyFallbackOpener()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20,
			() -> 20, () -> 0, () -> 3, System::currentTimeMillis, 25L);
		engine.load(CuratedCast.create(), 2);

		engine.requestAmbientConversation();
		ConversationTurnRequest request = listener.ambient.get(0);
		assertFalse(engine.isConversationActive(request.getConversationId()));
		engine.tick();
		assertEquals(1, listener.speech.size());
		for (int i = 0; i < 8; i++)
		{
			engine.tick();
		}
		assertEquals(1, listener.speech.size());
	}

	@Test
	public void busyAmbientRequestRetriesOneSessionThenTimesOut()
	{
		RecordingListener listener = new RecordingListener();
		listener.ambientStatus = SocialRequestStatus.BUSY;
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20,
			() -> 20, () -> 0, () -> 3, System::currentTimeMillis, 31L);
		engine.load(CuratedCast.create(), 2);
		engine.requestAmbientConversation();
		long id = listener.ambient.get(0).getConversationId();

		for (int i = 0; i < 10; i++)
		{
			engine.tick();
		}

		assertFalse(engine.isConversationActive(id));
		assertTrue(listener.ambient.size() > 1);
		assertTrue(listener.ambient.stream().allMatch(request -> request.getConversationId() == id));
	}

	@Test
	public void lostTurnCallbackCannotStickConversationForever()
	{
		RecordingListener listener = new RecordingListener();
		listener.ambientStatus = SocialRequestStatus.STARTED;
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20,
			() -> 20, () -> 0, () -> 3, System::currentTimeMillis, 61L);
		engine.load(CuratedCast.create(), 2);

		engine.requestAmbientConversation();
		long id = listener.ambient.get(0).getConversationId();
		// The model turn callback is lost: never deliver a reply.

		for (int i = 0; i < 500 && engine.isConversationActive(id); i++)
		{
			engine.tick();
		}

		assertFalse("lost turn must time out instead of sticking forever", engine.isConversationActive(id));
		int ambientBefore = listener.ambient.size();
		for (int i = 0; i < 400 && listener.ambient.size() == ambientBefore; i++)
		{
			engine.tick();
		}
		assertTrue("a new ambient conversation must become possible", listener.ambient.size() > ambientBefore);
		assertNotEquals(id, listener.ambient.get(listener.ambient.size() - 1).getConversationId());
	}

	@Test
	public void bareStopPhraseIsOrdinaryChatNotStopCommand()
	{
		RecordingListener listener = new RecordingListener();
		SimulationEngine engine = new SimulationEngine(listener, () -> 8, () -> 6, () -> 20, 67L);
		engine.load(CuratedCast.create(), 12);
		SimAgent agent = engine.getAgents().get(0);
		agent.enqueueFirst(SimAction.follow(200), 8);
		assertTrue(agent.isFollowing());

		engine.handleLocalChat("don't stop now " + agent.getProfile().getName(),
			agent.getPosition(), 12, 2.0, 0, 10_000L);

		assertTrue("bare stop must not end following", agent.isFollowing());
		assertFalse("the message must still reach the social model", listener.social.isEmpty());
	}

	@Test
	public void corruptPersistedFieldsFailValidation()
	{
		AgentRecord nullName = new AgentRecord(new AgentProfile(UUID.randomUUID(), null, "p", "g",
			AppearancePreset.MAN, .5, .5, .5, .5), DraynorLocation.VILLAGE_SQUARE);
		assertFalse(new CastState(Collections.singletonList(nullName)).isValid());

		AgentRecord nullActionType = new AgentRecord(new AgentProfile(UUID.randomUUID(), "Named", "p", "g",
			AppearancePreset.MAN, .5, .5, .5, .5), DraynorLocation.VILLAGE_SQUARE);
		nullActionType.setQueuedActions(Collections.singletonList(new SimAction()));
		assertFalse(new CastState(Collections.singletonList(nullActionType)).isValid());
	}

	private static final class RecordingListener implements SimulationListener
	{
		private final List<SimAgent> social = new ArrayList<>();
		private final List<Boolean> directSocial = new ArrayList<>();
		private final List<ConversationTurnRequest> ambient = new ArrayList<>();
		private final List<String> speech = new ArrayList<>();
		private SocialRequestStatus ambientStatus = SocialRequestStatus.UNAVAILABLE;

		@Override
		public void onSpeech(SimAgent agent, String message)
		{
			speech.add(message);
		}

		@Override
		public void onRoutineNeeded(SimAgent agent)
		{
		}

		@Override
		public void onSocialNeeded(SimAgent agent, String sanitizedPlayerMessage, boolean directRequest)
		{
			social.add(agent);
			directSocial.add(directRequest);
		}

		@Override
		public SocialRequestStatus onAmbientTurnNeeded(ConversationTurnRequest request)
		{
			ambient.add(request);
			return ambientStatus;
		}
	}
}
