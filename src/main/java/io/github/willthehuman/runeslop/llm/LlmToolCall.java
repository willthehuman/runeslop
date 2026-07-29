package io.github.willthehuman.runeslop.llm;

import com.google.gson.JsonObject;

public class LlmToolCall
{
	private final String id;
	private final String name;
	private final JsonObject arguments;

	public LlmToolCall(String id, String name, JsonObject arguments)
	{
		this.id = id;
		this.name = name;
		this.arguments = arguments;
	}

	public String getId()
	{
		return id;
	}

	public String getName()
	{
		return name;
	}

	public JsonObject getArguments()
	{
		return arguments;
	}
}
