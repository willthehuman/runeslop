package io.github.willthehuman.runeslop.agent;

import io.github.willthehuman.runeslop.sim.SimulationEngine;

public class SkillContext
{
	private final SimulationEngine engine;
	private final int queueLimit;
	private final String forcedSpeechTarget;
	private final long conversationId;
	private boolean speechQueued;

	public SkillContext(SimulationEngine engine, int queueLimit)
	{
		this(engine, queueLimit, null, 0);
	}

	public SkillContext(SimulationEngine engine, int queueLimit, String forcedSpeechTarget, long conversationId)
	{
		this.engine = engine;
		this.queueLimit = queueLimit;
		this.forcedSpeechTarget = forcedSpeechTarget;
		this.conversationId = conversationId;
	}

	public SimulationEngine getEngine()
	{
		return engine;
	}

	public int getQueueLimit()
	{
		return queueLimit;
	}

	public String speechTarget(String requestedTarget)
	{
		return forcedSpeechTarget == null ? requestedTarget : forcedSpeechTarget;
	}

	public long getConversationId()
	{
		return conversationId;
	}

	public boolean markSpeechQueued()
	{
		if (speechQueued)
		{
			return false;
		}
		speechQueued = true;
		return true;
	}

	public boolean isSpeechQueued()
	{
		return speechQueued;
	}
}
