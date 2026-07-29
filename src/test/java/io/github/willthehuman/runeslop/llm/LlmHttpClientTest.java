package io.github.willthehuman.runeslop.llm;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import io.github.willthehuman.runeslop.ModelProvider;
import io.github.willthehuman.runeslop.RuneSlopConfig;
import okhttp3.OkHttpClient;
import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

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

	@Test
	public void stripThinkingRemovesPairedBlock()
	{
		assertEquals("beforeafter", LlmHttpClient.stripThinking("before<think>reasoning</think>after"));
	}

	@Test
	public void stripThinkingKeepsSuffixAfterOrphanClose()
	{
		assertEquals("answer", LlmHttpClient.stripThinking("junk</think>answer"));
	}

	@Test
	public void stripThinkingDropsTailAfterOrphanOpen()
	{
		assertEquals("answer", LlmHttpClient.stripThinking("answer<think>tail"));
	}

	@Test
	public void stripThinkingLeavesCleanTextAlone()
	{
		assertEquals("just a line", LlmHttpClient.stripThinking("just a line"));
	}

	@Test(expected = RuntimeException.class)
	public void parseRejectsEmptyPayload()
	{
		LlmHttpClient.parse(ModelProvider.OPENROUTER, "");
	}

	@Test(expected = IllegalArgumentException.class)
	public void parseRejectsOpenRouterShapeWithoutChoices()
	{
		LlmHttpClient.parse(ModelProvider.OPENROUTER, "{\"model\":\"x\"}");
	}

	@Test
	public void parsesContentOnlyOllamaResponse()
	{
		LlmResponse response = LlmHttpClient.parse(ModelProvider.OLLAMA, "{\"message\":{\"content\":\"just text\"}}");
		assertEquals("just text", response.getContent());
		assertTrue(response.getToolCalls().isEmpty());
	}

	@Test
	public void submitRejectsNonLoopbackOllamaEndpointSynchronously()
	{
		RecordingCallback callback = submit(config("http://example.com", false, ""), ModelProvider.OLLAMA);
		assertTrue(callback.reason.contains("loopback"));
	}

	@Test
	public void submitRejectsOpenRouterWhenDisabled()
	{
		RecordingCallback callback = submit(config("http://127.0.0.1:11434", false, ""), ModelProvider.OPENROUTER);
		assertTrue(callback.reason.contains("disabled"));
	}

	@Test
	public void submitRejectsOpenRouterWithoutKey()
	{
		Assume.assumeTrue(System.getenv("OPENROUTER_API_KEY") == null);
		RecordingCallback callback = submit(config("http://127.0.0.1:11434", true, ""), ModelProvider.OPENROUTER);
		assertTrue(callback.reason.contains("API key"));
	}

	private static RecordingCallback submit(RuneSlopConfig config, ModelProvider provider)
	{
		LlmHttpClient client = new LlmHttpClient(new OkHttpClient(), new Gson(), config);
		RecordingCallback callback = new RecordingCallback();
		client.submit(provider, "model", "system", "user", new JsonArray(), callback);
		assertNotNull("endpoint validation must fail synchronously", callback.reason);
		return callback;
	}

	private static RuneSlopConfig config(String ollamaEndpoint, boolean openRouterEnabled, String openRouterKey)
	{
		return new RuneSlopConfig()
		{
			@Override
			public String ollamaEndpoint()
			{
				return ollamaEndpoint;
			}

			@Override
			public boolean enableOpenRouter()
			{
				return openRouterEnabled;
			}

			@Override
			public String openRouterApiKey()
			{
				return openRouterKey;
			}
		};
	}

	private static final class RecordingCallback implements LlmCallback
	{
		private String reason;

		@Override
		public void onSuccess(LlmResponse response)
		{
			throw new AssertionError("expected synchronous failure");
		}

		@Override
		public void onFailure(String failureReason)
		{
			this.reason = failureReason;
		}
	}
}
