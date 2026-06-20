package io.github.willthehuman.runeslop.llm;

import io.github.willthehuman.runeslop.ModelProvider;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LlmHttpClientTest
{
	@Test
	public void parsesOllamaObjectArguments()
	{
		String json = "{\"message\":{\"content\":\"\",\"tool_calls\":[{\"function\":{\"name\":\"idle\",\"arguments\":{\"duration_seconds\":20}}}]}}";
		LlmResponse response = LlmHttpClient.parse(ModelProvider.OLLAMA, json);
		assertEquals(1, response.getToolCalls().size());
		assertEquals("idle", response.getToolCalls().get(0).getName());
		assertEquals(20, response.getToolCalls().get(0).getArguments().get("duration_seconds").getAsInt());
	}

	@Test
	public void parsesOpenRouterStringArguments()
	{
		String json = "{\"choices\":[{\"message\":{\"content\":null,\"tool_calls\":[{\"id\":\"x\",\"function\":{\"name\":\"speak\",\"arguments\":\"{\\\"message\\\":\\\"hey\\\"}\"}}]}}]}";
		LlmResponse response = LlmHttpClient.parse(ModelProvider.OPENROUTER, json);
		assertEquals("hey", response.getToolCalls().get(0).getArguments().get("message").getAsString());
	}
}
