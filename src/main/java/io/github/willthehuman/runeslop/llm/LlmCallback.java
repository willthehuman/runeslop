package io.github.willthehuman.runeslop.llm;

/**
 * Receives exactly one of {@link #onSuccess} or {@link #onFailure}. Async outcomes arrive on
 * OkHttp pool threads; endpoint-validation failures arrive synchronously on the calling thread.
 * Callers must marshal to the client thread themselves.
 */
public interface LlmCallback
{
	void onSuccess(LlmResponse response);

	void onFailure(String reason);
}
