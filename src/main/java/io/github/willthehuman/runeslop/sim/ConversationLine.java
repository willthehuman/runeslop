package io.github.willthehuman.runeslop.sim;

public final class ConversationLine
{
	private final String speaker;
	private final String message;

	public ConversationLine(String speaker, String message)
	{
		this.speaker = speaker;
		this.message = message;
	}

	public String getSpeaker()
	{
		return speaker;
	}

	public String getMessage()
	{
		return message;
	}
}
