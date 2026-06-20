package io.github.willthehuman.runeslop.sim;

import java.util.Objects;

public class SimAction
{
	private ActivityType type;
	private DraynorLocation destination;
	private int durationTicks;
	private String text;
	private String target;

	public SimAction()
	{
	}

	private SimAction(ActivityType type, DraynorLocation destination, int durationTicks, String text, String target)
	{
		this.type = Objects.requireNonNull(type);
		this.destination = destination;
		this.durationTicks = durationTicks;
		this.text = text;
		this.target = target;
	}

	public static SimAction navigate(DraynorLocation destination)
	{
		return new SimAction(ActivityType.NAVIGATE, Objects.requireNonNull(destination), 0, null, null);
	}

	public static SimAction activity(ActivityType type, DraynorLocation location, int durationTicks)
	{
		return new SimAction(type, location, durationTicks, null, null);
	}

	public static SimAction speak(String text, String target)
	{
		return new SimAction(ActivityType.SPEAK, null, 1, text, target);
	}

	public static SimAction emote(String emote)
	{
		return new SimAction(ActivityType.EMOTE, null, 4, emote, null);
	}

	public ActivityType getType()
	{
		return type;
	}

	public DraynorLocation getDestination()
	{
		return destination;
	}

	public int getDurationTicks()
	{
		return durationTicks;
	}

	public String getText()
	{
		return text;
	}

	public String getTarget()
	{
		return target;
	}

	public boolean isInterruptible()
	{
		return type != ActivityType.NAVIGATE && type != ActivityType.EMOTE;
	}
}
