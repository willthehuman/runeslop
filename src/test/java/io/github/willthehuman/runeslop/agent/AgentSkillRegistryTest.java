package io.github.willthehuman.runeslop.agent;

import com.google.gson.JsonObject;
import io.github.willthehuman.runeslop.sim.CuratedCast;
import io.github.willthehuman.runeslop.sim.ConversationTurnRequest;
import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.FishingMethod;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import io.github.willthehuman.runeslop.sim.SimulationEngine;
import io.github.willthehuman.runeslop.sim.SimulationListener;
import io.github.willthehuman.runeslop.sim.SocialRequestStatus;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AgentSkillRegistryTest
{
	private AgentSkillRegistry registry;
	private SimulationEngine engine;
	private SimAgent agent;

	@Before
	public void setUp()
	{
		registry = new AgentSkillRegistry();
		engine = new SimulationEngine(new NoopListener(), () -> 12, () -> 6, () -> 4, 3L);
		engine.load(CuratedCast.create(), 1);
		agent = engine.getAgents().get(0);
	}

	@Test
	public void rejectsUnknownSkillsAndInvalidActivityLocations()
	{
		SkillContext context = new SkillContext(engine, 12);
		assertFalse(registry.apply("teleport", agent, new JsonObject(), context).isAccepted());

		JsonObject arguments = new JsonObject();
		arguments.addProperty("destination", "BANK_NORTH");
		arguments.addProperty("duration_seconds", 45);
		assertFalse(registry.apply("fish", agent, arguments, context).isAccepted());
	}

	@Test
	public void queuesValidActivitiesAndBoundsMemory()
	{
		SkillContext context = new SkillContext(engine, 12);
		JsonObject fish = new JsonObject();
		fish.addProperty("destination", "FISHING_NORTH");
		fish.addProperty("duration_seconds", 999);
		assertTrue(registry.apply("fish", agent, fish, context).isAccepted());

		for (int i = 0; i < 9; i++)
		{
			JsonObject memory = new JsonObject();
			memory.addProperty("fact", "fact " + i);
			registry.apply("remember", agent, memory, context);
		}
		assertTrue(agent.getRecord().getMemory().getFacts().size() <= 4);
	}

	@Test
	public void preservesFishingMethodAndQueuesBoundedFollow()
	{
		SkillContext context = new SkillContext(engine, 12, null, 0, true);
		JsonObject fish = new JsonObject();
		fish.addProperty("destination", "FISHING_NORTH");
		fish.addProperty("duration_seconds", 45);
		fish.addProperty("fishing_method", "ROD");
		assertTrue(registry.apply("fish", agent, fish, context).isAccepted());
		assertTrue(agent.snapshotSchedule().stream().anyMatch(action ->
			action.getType() == ActivityType.FISH && action.getFishingMethod() == FishingMethod.ROD));

		assertTrue(registry.apply("follow_player", agent, new JsonObject(), context).isAccepted());
		assertTrue(agent.isFollowing());
	}

	@Test
	public void oldFishingActionsDefaultToNet()
	{
		SimAction action = SimAction.activity(ActivityType.FISH,
			io.github.willthehuman.runeslop.sim.DraynorLocation.FISHING_NORTH, 20);
		assertEquals(FishingMethod.NET, action.getFishingMethod());
	}

	@Test
	public void acceptsExpandedEmotesAndRejectsInvalidOnes()
	{
		SkillContext context = new SkillContext(engine, 12);
		for (String emote : new String[]{"DANCE", "BOW", "CLAP", "SHRUG", "CRY"})
		{
			JsonObject arguments = new JsonObject();
			arguments.addProperty("emote", emote);
			assertTrue("expected " + emote + " to be accepted",
				registry.apply("emote", agent, arguments, context).isAccepted());
		}

		JsonObject invalid = new JsonObject();
		invalid.addProperty("emote", "BREAKDANCE");
		assertFalse(registry.apply("emote", agent, invalid, context).isAccepted());
	}

	@Test
	public void socialEmoteIsQueuedPromptlyAsEmoteAction()
	{
		SkillContext context = new SkillContext(engine, 12, null, 0, true);
		JsonObject arguments = new JsonObject();
		arguments.addProperty("emote", "WAVE");
		assertTrue(registry.apply("emote", agent, arguments, context).isAccepted());

		SimAction first = agent.snapshotSchedule().get(0);
		assertEquals(ActivityType.EMOTE, first.getType());
		assertEquals("WAVE", first.getText());
	}

	@Test
	public void conversationContextForcesTargetAndMetadata()
	{
		SkillContext context = new SkillContext(engine, 12, "OtherAgent", 42);
		JsonObject speech = new JsonObject();
		speech.addProperty("message", "heard you");
		speech.addProperty("target", "player");
		assertTrue(registry.apply("speak", agent, speech, context).isAccepted());

		agent.tick();
		SimAction started = agent.consumeStartedAction();
		assertEquals("OtherAgent", started.getTarget());
		assertEquals(42, started.getConversationId());
		assertFalse(agent.snapshotSchedule().stream().anyMatch(SimAction::isConversationAction));
	}

	private static final class NoopListener implements SimulationListener
	{
		@Override public void onSpeech(SimAgent agent, String message) { }
		@Override public void onRoutineNeeded(SimAgent agent) { }
		@Override public void onSocialNeeded(SimAgent agent, String sanitizedPlayerMessage, boolean directRequest) { }
		@Override public SocialRequestStatus onAmbientTurnNeeded(ConversationTurnRequest request) { return SocialRequestStatus.UNAVAILABLE; }
	}
}
