package io.github.willthehuman.runeslop.sim;

public interface SimulationListener
{
	void onSpeech(SimAgent agent, String message);

	void onRoutineNeeded(SimAgent agent);

	void onSocialNeeded(SimAgent agent, String sanitizedPlayerMessage, boolean directRequest);

	SocialRequestStatus onAmbientTurnNeeded(ConversationTurnRequest request);
}
