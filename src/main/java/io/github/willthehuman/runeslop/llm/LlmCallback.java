package io.github.willthehuman.runeslop.llm;

public interface LlmCallback
{
	void onSuccess(LlmResponse response);

	void onFailure(String reason);
}
