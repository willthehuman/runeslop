package io.github.willthehuman.runeslop.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.willthehuman.runeslop.ModelProvider;
import io.github.willthehuman.runeslop.RuneSlopConfig;
import io.github.willthehuman.runeslop.llm.LlmCallback;
import io.github.willthehuman.runeslop.llm.LlmHttpClient;
import io.github.willthehuman.runeslop.llm.LlmResponse;
import io.github.willthehuman.runeslop.llm.LlmToolCall;
import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.ConversationLine;
import io.github.willthehuman.runeslop.sim.ConversationTurnRequest;
import io.github.willthehuman.runeslop.sim.CuratedCast;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import io.github.willthehuman.runeslop.sim.SimulationEngine;
import io.github.willthehuman.runeslop.sim.SimulationListener;
import io.github.willthehuman.runeslop.sim.SocialRequestStatus;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AgentModelRouterTest
{
	private FakeHttpClient httpClient;
	private SimulationEngine engine;
	private AgentModelRouter router;
	private final AtomicInteger persisted = new AtomicInteger();

	@Before
	public void setUp()
	{
		httpClient = new FakeHttpClient();
		engine = new SimulationEngine(new NoopListener(), () -> 20, () -> 6, () -> 20, 3L);
		router = new AgentModelRouter(config(2, ModelProvider.OLLAMA, ModelProvider.OLLAMA),
			Runnable::run, httpClient, new AgentSkillRegistry(), engine, persisted::incrementAndGet);
		router.start();
	}

	@Test
	public void thirdRequestBeyondConcurrencyCapFallsBackWithoutSubmit()
	{
		SimAgent first = agent(0);
		SimAgent second = agent(1);
		SimAgent third = agent(2);
		router.requestRoutine(first);
		router.requestRoutine(second);
		assertEquals(2, httpClient.submitted.size());
		assertTrue(first.isRoutineInFlight());

		router.requestRoutine(third);

		assertEquals("capped request must not submit", 2, httpClient.submitted.size());
		assertFalse(third.isRoutineInFlight());
		assertTrue("capped request must queue a deterministic fallback plan", third.getQueueSize() > 0);
	}

	@Test
	public void stopInvalidatesInFlightGeneration()
	{
		engine.load(CuratedCast.create(), 1);
		SimAgent target = engine.getAgents().get(0);
		router.requestRoutine(target);
		FakeHttpClient.Request request = httpClient.submitted.get(0);
		router.stop();
		assertFalse(target.isRoutineInFlight());
		List<SimAction> queueBefore = target.snapshotSchedule();

		request.callback.onSuccess(new LlmResponse("", Collections.singletonList(speak("late"))));

		assertEquals("late callback must not apply actions", queueBefore, target.snapshotSchedule());
		assertEquals(0, persisted.get());
	}

	@Test
	public void socialFailureFallsBackToSpeak()
	{
		SimAgent target = agent(2);
		router.requestSocial(target, "hello there", false);
		FakeHttpClient.Request request = httpClient.submitted.get(0);

		request.callback.onFailure("network failure");

		assertFalse(target.isSocialInFlight());
		List<SimAction> queue = target.snapshotSchedule();
		assertFalse(queue.isEmpty());
		assertEquals(ActivityType.SPEAK, queue.get(0).getType());
	}

	@Test
	public void ambientTurnMapsBusyUnavailableAndStarted()
	{
		SimAgent speaker = agent(0);
		SimAgent recipient = agent(1);
		speaker.setSocialInFlight(true);
		assertEquals(SocialRequestStatus.BUSY, router.requestAmbientTurn(turn(speaker, recipient)));
		speaker.setSocialInFlight(false);

		AgentModelRouter disabled = new AgentModelRouter(config(2, ModelProvider.OLLAMA, ModelProvider.DISABLED),
			Runnable::run, httpClient, new AgentSkillRegistry(), engine, persisted::incrementAndGet);
		disabled.start();
		assertEquals(SocialRequestStatus.UNAVAILABLE, disabled.requestAmbientTurn(turn(speaker, recipient)));

		assertEquals(SocialRequestStatus.STARTED, router.requestAmbientTurn(turn(speaker, recipient)));
		assertTrue(speaker.isSocialInFlight());
	}

	@Test
	public void capsToolCallsAtEight()
	{
		SimAgent target = agent(3);
		router.requestRoutine(target);
		FakeHttpClient.Request request = httpClient.submitted.get(0);
		List<LlmToolCall> calls = new ArrayList<>();
		for (int i = 0; i < 9; i++)
		{
			calls.add(emote());
		}

		request.callback.onSuccess(new LlmResponse("", calls));

		int emotes = 0;
		for (SimAction action : target.snapshotSchedule())
		{
			if (action.getType() == ActivityType.EMOTE)
			{
				emotes++;
			}
		}
		assertEquals(8, emotes);
	}

	@Test
	public void appliesSpeakAfterOtherTools()
	{
		SimAgent target = agent(4);
		router.requestSocial(target, "wave at me", false);
		FakeHttpClient.Request request = httpClient.submitted.get(0);

		request.callback.onSuccess(new LlmResponse("", Arrays.asList(speak("hey"), emote())));

		List<SimAction> queue = target.snapshotSchedule();
		assertEquals(2, queue.size());
		assertEquals(ActivityType.SPEAK, queue.get(0).getType());
		assertEquals(ActivityType.EMOTE, queue.get(1).getType());
		assertEquals(1, persisted.get());
	}

	@Test
	public void drainsPendingDirectRequestAfterCompletion()
	{
		SimAgent target = agent(5);
		router.requestSocial(target, "first question", true);
		assertEquals(1, httpClient.submitted.size());

		router.requestSocial(target, "second question", true);
		assertEquals("pending direct must wait for the in-flight turn", 1, httpClient.submitted.size());

		httpClient.submitted.get(0).callback.onSuccess(
			new LlmResponse("", Collections.singletonList(speak("one sec"))));

		assertEquals(2, httpClient.submitted.size());
		assertTrue(httpClient.submitted.get(1).userPrompt.contains("second question"));
		assertTrue(target.isSocialInFlight());
	}

	private static SimAgent agent(int index)
	{
		return new SimAgent(CuratedCast.create().getAgents().get(index));
	}

	private static ConversationTurnRequest turn(SimAgent speaker, SimAgent recipient)
	{
		return new ConversationTurnRequest(1L, speaker, recipient, new ArrayList<ConversationLine>(), 1, 3);
	}

	private static LlmToolCall speak(String message)
	{
		JsonObject arguments = new JsonObject();
		arguments.addProperty("message", message);
		return new LlmToolCall("s", "speak", arguments);
	}

	private static LlmToolCall emote()
	{
		JsonObject arguments = new JsonObject();
		arguments.addProperty("emote", "WAVE");
		return new LlmToolCall("e", "emote", arguments);
	}

	private static RuneSlopConfig config(int maxConcurrent, ModelProvider routine, ModelProvider social)
	{
		return new RuneSlopConfig()
		{
			@Override
			public int maxConcurrentRequests()
			{
				return maxConcurrent;
			}

			@Override
			public ModelProvider routineProvider()
			{
				return routine;
			}

			@Override
			public ModelProvider socialProvider()
			{
				return social;
			}

			@Override
			public int actionQueueLimit()
			{
				return 20;
			}
		};
	}

	private static final class FakeHttpClient extends LlmHttpClient
	{
		private final List<Request> submitted = new ArrayList<>();

		private FakeHttpClient()
		{
			super(null, null, null);
		}

		@Override
		public void submit(ModelProvider provider, String model, String systemPrompt, String userPrompt,
			JsonArray tools, LlmCallback callback)
		{
			submitted.add(new Request(userPrompt, callback));
		}

		@Override
		public void cancelAll()
		{
		}

		private static final class Request
		{
			private final String userPrompt;
			private final LlmCallback callback;

			private Request(String userPrompt, LlmCallback callback)
			{
				this.userPrompt = userPrompt;
				this.callback = callback;
			}
		}
	}

	private static final class NoopListener implements SimulationListener
	{
		@Override
		public void onSpeech(SimAgent agent, String message)
		{
		}

		@Override
		public void onRoutineNeeded(SimAgent agent)
		{
		}

		@Override
		public void onSocialNeeded(SimAgent agent, String sanitizedPlayerMessage, boolean directRequest)
		{
		}

		@Override
		public SocialRequestStatus onAmbientTurnNeeded(ConversationTurnRequest request)
		{
			return SocialRequestStatus.UNAVAILABLE;
		}
	}
}
