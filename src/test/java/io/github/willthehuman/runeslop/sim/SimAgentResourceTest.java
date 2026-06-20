package io.github.willthehuman.runeslop.sim;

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
}
