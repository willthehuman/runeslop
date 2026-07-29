package io.github.willthehuman.runeslop.agent;

import com.google.gson.JsonObject;
import io.github.willthehuman.runeslop.sim.SimAgent;

public interface AgentSkill
{
	String getName();

	JsonObject getToolSchema();

	SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context);
}
