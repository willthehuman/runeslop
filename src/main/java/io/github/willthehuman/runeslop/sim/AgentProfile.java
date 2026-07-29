package io.github.willthehuman.runeslop.sim;

import java.util.UUID;

public class AgentProfile
{
	private UUID id;
	private String name;
	private String personality;
	private String goal;
	private AppearancePreset appearance;
	private double sociability;
	private double curiosity;
	private double patience;
	private double responseChance;

	public AgentProfile()
	{
	}

	public AgentProfile(UUID id, String name, String personality, String goal, AppearancePreset appearance,
		double sociability, double curiosity, double patience, double responseChance)
	{
		this.id = id;
		this.name = name;
		this.personality = personality;
		this.goal = goal;
		this.appearance = appearance;
		this.sociability = sociability;
		this.curiosity = curiosity;
		this.patience = patience;
		this.responseChance = responseChance;
	}

	public UUID getId()
	{
		return id;
	}

	public String getName()
	{
		return name;
	}

	public String getPersonality()
	{
		return personality;
	}

	public String getGoal()
	{
		return goal;
	}

	public AppearancePreset getAppearance()
	{
		return appearance;
	}

	public double getSociability()
	{
		return sociability;
	}

	public double getCuriosity()
	{
		return curiosity;
	}

	public double getPatience()
	{
		return patience;
	}

	public double getResponseChance()
	{
		return responseChance;
	}
}
