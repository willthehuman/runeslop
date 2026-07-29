package io.github.willthehuman.runeslop.sim;

import java.util.Objects;

public class SimAction
{
	private ActivityType type;
	private DraynorLocation destination;
	private int durationTicks;
	private String text;
	private String target;
	private long conversationId;
	private FishingMethod fishingMethod;

	public SimAction()
	{
	}

	private SimAction(ActivityType type, DraynorLocation destination, int durationTicks, String text, String target,
		long conversationId)
	{
		this.type = Objects.requireNonNull(type);
		this.destination = destination;
		this.durationTicks = durationTicks;
		this.text = text;
		this.target = target;
		this.conversationId = conversationId;
	}

	public static SimAction navigate(DraynorLocation destination)
	{
		return new SimAction(ActivityType.NAVIGATE, Objects.requireNonNull(destination), 0, null, null, 0);
	}

	public static SimAction activity(ActivityType type, DraynorLocation location, int durationTicks)
	{
		return new SimAction(type, location, durationTicks, null, null, 0);
	}

	public static SimAction fish(DraynorLocation location, int durationTicks, FishingMethod method)
	{
		SimAction action = activity(ActivityType.FISH, location, durationTicks);
		action.fishingMethod = method == null ? FishingMethod.NET : method;
		return action;
	}

	public static SimAction follow(int durationTicks)
	{
		return new SimAction(ActivityType.FOLLOW, null, Math.max(1, durationTicks), null, "player", 0);
	}

	public static SimAction speak(String text, String target)
	{
		return new SimAction(ActivityType.SPEAK, null, 1, text, target, 0);
	}

	public static SimAction conversationSpeak(String text, String target, long conversationId)
	{
		if (conversationId <= 0)
		{
			throw new IllegalArgumentException("conversationId must be positive");
		}
		return new SimAction(ActivityType.SPEAK, null, 1, text, target, conversationId);
	}

	public static SimAction emote(String emote)
	{
		return new SimAction(ActivityType.EMOTE, null, 4, emote, null, 0);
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

	public long getConversationId()
	{
		return conversationId;
	}

	public FishingMethod getFishingMethod()
	{
		return type == ActivityType.FISH
			? fishingMethod == null ? FishingMethod.NET : fishingMethod
			: null;
	}

	public boolean isConversationAction()
	{
		return conversationId > 0;
	}

	public boolean isInterruptible()
	{
		return type != ActivityType.NAVIGATE && type != ActivityType.EMOTE;
	}
}
