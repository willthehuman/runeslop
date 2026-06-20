package io.github.willthehuman.runeslop.agent;

import io.github.willthehuman.runeslop.sim.SimulationEngine;

public class SkillContext
{
	private final SimulationEngine engine;
	private final int queueLimit;

	public SkillContext(SimulationEngine engine, int queueLimit)
	{
		this.engine = engine;
		this.queueLimit = queueLimit;
	}

	public SimulationEngine getEngine()
	{
		return engine;
	}

	public int getQueueLimit()
	{
		return queueLimit;
	}
}
