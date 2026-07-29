package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ConversationTurnRequest
{
	private final long conversationId;
	private final SimAgent speaker;
	private final SimAgent recipient;
	private final List<ConversationLine> transcript;
	private final int lineNumber;
	private final int maxLines;

	public ConversationTurnRequest(long conversationId, SimAgent speaker, SimAgent recipient,
		List<ConversationLine> transcript, int lineNumber, int maxLines)
	{
		this.conversationId = conversationId;
		this.speaker = speaker;
		this.recipient = recipient;
		this.transcript = Collections.unmodifiableList(new ArrayList<>(transcript));
		this.lineNumber = lineNumber;
		this.maxLines = maxLines;
	}

	public long getConversationId()
	{
		return conversationId;
	}

	public SimAgent getSpeaker()
	{
		return speaker;
	}

	public SimAgent getRecipient()
	{
		return recipient;
	}

	public List<ConversationLine> getTranscript()
	{
		return transcript;
	}

	public int getLineNumber()
	{
		return lineNumber;
	}

	public int getMaxLines()
	{
		return maxLines;
	}
}
