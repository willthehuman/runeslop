package io.github.willthehuman.runeslop.llm;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.willthehuman.runeslop.ModelProvider;
import io.github.willthehuman.runeslop.RuneSlopConfig;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

@Slf4j
public class LlmHttpClient
{
	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
	private static final String OPENROUTER_URL = "https://openrouter.ai/api/v1/chat/completions";
	private static final int OPENROUTER_MAX_COMPLETION_TOKENS = 220;

	private final OkHttpClient httpClient;
	private final Gson gson;
	private final RuneSlopConfig config;
	private final Set<Call> calls = Collections.synchronizedSet(new HashSet<>());

	@Inject
	public LlmHttpClient(OkHttpClient httpClient, Gson gson, RuneSlopConfig config)
	{
		this.httpClient = httpClient;
		this.gson = gson;
		this.config = config;
	}

	public void submit(ModelProvider provider, String model, String systemPrompt, String userPrompt,
		JsonArray tools, LlmCallback callback)
	{
		Endpoint endpoint;
		try
		{
			endpoint = endpoint(provider);
		}
		catch (IllegalArgumentException ex)
		{
			callback.onFailure(ex.getMessage());
			return;
		}

		JsonObject body = new JsonObject();
		body.addProperty("model", model == null ? "" : model.trim());
		body.addProperty("stream", false);
		JsonArray messages = new JsonArray();
		messages.add(message("system", systemPrompt));
		messages.add(message("user", userPrompt));
		body.add("messages", messages);
		body.add("tools", tools == null ? new JsonArray() : tools.deepCopy());
		if (provider == ModelProvider.OPENROUTER)
		{
			body.addProperty("max_completion_tokens", OPENROUTER_MAX_COMPLETION_TOKENS);
		}
		else
		{
			body.addProperty("think", false);
		}

		Request.Builder request = new Request.Builder()
			.url(endpoint.url)
			.post(RequestBody.create(JSON, gson.toJson(body)))
			.header("Content-Type", "application/json");
		if (endpoint.apiKey != null)
		{
			request.header("Authorization", "Bearer " + endpoint.apiKey);
		}

		OkHttpClient timedClient = httpClient.newBuilder()
			.callTimeout(Math.max(1, config.requestTimeout()), TimeUnit.SECONDS)
			.build();
		Call call = timedClient.newCall(request.build());
		calls.add(call);
		call.enqueue(new Callback()
		{
			@Override
			public void onFailure(Call failedCall, IOException exception)
			{
				calls.remove(failedCall);
				if (!failedCall.isCanceled())
				{
					log.debug("Model request failed: {}", exception.getMessage());
				}
				callback.onFailure(failedCall.isCanceled() ? "cancelled" : "network failure");
			}

			@Override
			public void onResponse(Call completedCall, Response response)
			{
				calls.remove(completedCall);
				try (Response closeable = response)
				{
					ResponseBody responseBody = closeable.body();
					String json = responseBody == null ? "" : responseBody.string();
					if (!closeable.isSuccessful())
					{
						log.debug("Model request returned HTTP {}", closeable.code());
						callback.onFailure("HTTP " + closeable.code());
						return;
					}
					callback.onSuccess(parse(provider, json));
				}
				catch (RuntimeException | IOException ex)
				{
					log.debug("Unable to parse model response", ex);
					callback.onFailure("invalid response");
				}
			}
		});
	}

	public void cancelAll()
	{
		Call[] snapshot;
		synchronized (calls)
		{
			snapshot = calls.toArray(new Call[0]);
			calls.clear();
		}
		for (Call call : snapshot)
		{
			call.cancel();
		}
	}

	private Endpoint endpoint(ModelProvider provider)
	{
		if (provider == ModelProvider.OLLAMA)
		{
			HttpUrl base = HttpUrl.parse(config.ollamaEndpoint());
			if (base == null || !isLoopback(base.host()))
			{
				throw new IllegalArgumentException("Ollama endpoint must use localhost or loopback");
			}
			HttpUrl url = base.newBuilder().encodedPath("/api/chat").build();
			return new Endpoint(url, null);
		}
		if (provider == ModelProvider.OPENROUTER)
		{
			if (!config.enableOpenRouter())
			{
				throw new IllegalArgumentException("OpenRouter is disabled");
			}
			String environmentKey = System.getenv("OPENROUTER_API_KEY");
			String key = environmentKey != null && !environmentKey.trim().isEmpty()
				? environmentKey.trim() : config.openRouterApiKey().trim();
			if (key.isEmpty())
			{
				throw new IllegalArgumentException("OpenRouter API key is missing");
			}
			return new Endpoint(HttpUrl.get(OPENROUTER_URL), key);
		}
		throw new IllegalArgumentException("Model provider is disabled");
	}

	private static boolean isLoopback(String host)
	{
		return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host)
			|| "0:0:0:0:0:0:0:1".equals(host);
	}

	private static JsonObject message(String role, String content)
	{
		JsonObject message = new JsonObject();
		message.addProperty("role", role);
		message.addProperty("content", content);
		return message;
	}

	static LlmResponse parse(ModelProvider provider, String json)
	{
		JsonObject root = new JsonParser().parse(json).getAsJsonObject();
		JsonObject message;
		if (provider == ModelProvider.OLLAMA)
		{
			message = root.getAsJsonObject("message");
		}
		else
		{
			JsonArray choices = root.getAsJsonArray("choices");
			if (choices == null || choices.size() == 0)
			{
				throw new IllegalArgumentException("Missing choices");
			}
			message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
		}
		if (message == null)
		{
			throw new IllegalArgumentException("Missing message");
		}

		String content = stripThinking(string(message, "content"));
		List<LlmToolCall> toolCalls = new ArrayList<>();
		JsonArray calls = message.getAsJsonArray("tool_calls");
		if (calls != null)
		{
			for (JsonElement element : calls)
			{
				JsonObject call = element.getAsJsonObject();
				JsonObject function = call.getAsJsonObject("function");
				if (function == null)
				{
					continue;
				}
				JsonObject arguments = parseArguments(function.get("arguments"));
				toolCalls.add(new LlmToolCall(string(call, "id"), string(function, "name"), arguments));
			}
		}
		return new LlmResponse(content, toolCalls);
	}

	private static JsonObject parseArguments(JsonElement element)
	{
		if (element == null || element.isJsonNull())
		{
			return new JsonObject();
		}
		if (element.isJsonObject())
		{
			return element.getAsJsonObject();
		}
		if (element.isJsonPrimitive())
		{
			JsonElement parsed = new JsonParser().parse(element.getAsString());
			return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
		}
		return new JsonObject();
	}

	/**
	 * Removes chain-of-thought reasoning that thinking-capable models (notably via Ollama)
	 * sometimes emit inline despite the {@code think:false} request flag, so only the final
	 * answer reaches the cast. Handles well-formed {@code <think>...
	 */
	static String stripThinking(String content)
	{
		if (content == null || content.isEmpty())
		{
			return content == null ? "" : content;
		}
		String cleaned = content.replaceAll("(?is)<think>.*?</think>", "");
		int close = cleaned.lastIndexOf("</think>");
		if (close >= 0)
		{
			cleaned = cleaned.substring(close + "</think>".length());
		}
		cleaned = cleaned.replaceAll("(?is)<think>.*$", "");
		return cleaned.trim();
	}

	private static String string(JsonObject object, String name)
	{
		JsonElement element = object.get(name);
		return element == null || element.isJsonNull() || !element.isJsonPrimitive() ? "" : element.getAsString();
	}

	private static final class Endpoint
	{
		private final HttpUrl url;
		private final String apiKey;

		private Endpoint(HttpUrl url, String apiKey)
		{
			this.url = url;
			this.apiKey = apiKey;
		}
	}
}
