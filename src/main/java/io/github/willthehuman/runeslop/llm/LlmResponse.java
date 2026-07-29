package io.github.willthehuman.runeslop.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LlmResponse
{
	private final String content;
	private final List<LlmToolCall> toolCalls;

	public LlmResponse(String content, List<LlmToolCall> toolCalls)
	{
		this.content = content == null ? "" : content;
		this.toolCalls = toolCalls == null ? Collections.emptyList()
			: Collections.unmodifiableList(new ArrayList<>(toolCalls));
	}

	public String getContent()
	{
		return content;
	}

	public List<LlmToolCall> getToolCalls()
	{
		return toolCalls;
	}
}
