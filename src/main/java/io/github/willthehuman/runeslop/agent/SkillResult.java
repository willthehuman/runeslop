package io.github.willthehuman.runeslop.agent;

public class SkillResult
{
	private final boolean accepted;
	private final String message;

	private SkillResult(boolean accepted, String message)
	{
		this.accepted = accepted;
		this.message = message;
	}

	public static SkillResult accepted(String message)
	{
		return new SkillResult(true, message);
	}

	public static SkillResult rejected(String message)
	{
		return new SkillResult(false, message);
	}

	public boolean isAccepted()
	{
		return accepted;
	}

	public String getMessage()
	{
		return message;
	}
}
