# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

@AGENTS.md

## What this is

RuneSlop is a **private, sideloaded** RuneLite plugin that populates Draynor Village
with client-side simulated "ghost" players. Puppets never send game actions, input,
or packets — all movement, skilling, and chat exist only in the local client. This
plugin is intentionally **not** Plugin Hub eligible (RuneLite rejects content
simulation), so the boss/PvP/menu hub restrictions in AGENTS.md are not the binding
concern here; the privacy and threading rules still are.

## Commands

```sh
./gradlew clean test        # run all JUnit tests
./gradlew test --tests 'io.github.willthehuman.runeslop.sim.SimulationEngineTest'   # single test class
./gradlew run               # launch the RuneLite dev client with the plugin sideloaded
./gradlew shadowJar         # build the fat jar
```

`run`/`shadowJar` use `sourceSets.test.runtimeClasspath` and the entrypoint
`RuneSlopPluginTest.main` (which calls `ExternalPluginManager.loadBuiltin`) — this is
the standard example-plugin template wiring, not a real test. Java 11 is required.

Per AGENTS.md: you cannot verify in-game behavior yourself. A clean JVM start is not a
passing test — offer to run `./gradlew run` and tell the user what to exercise.

## Architecture

The plugin is a pipeline from a per-tick **simulation** to async **LLM planning** to
**rendering**, coordinated by `RuneSlopPlugin`.

**`RuneSlopPlugin`** — wires everything via Guice `@Inject` and implements
`SimulationListener`. Key lifecycle concept: `populationVisible` gates almost all work
and is recomputed every `GameTick` by `refreshPopulationVisibility()`. The cast only
runs/renders when loaded, not paused, logged in, and the local player is inside the
Draynor zone (`DraynorLocation.isInZone`). Leaving the zone or logging out tears down
the model router and puppets.

**`sim/` — deterministic simulation core (no RuneLite/network deps).**
- `SimulationEngine` advances all `SimAgent`s each game tick, fires `SimulationListener`
  callbacks (`onSpeech`, `onRoutineNeeded`, `onSocialNeeded`, `onAmbientSocialNeeded`),
  and provides the **fallback** behaviors (`addFallbackPlan`, `addFallbackReply`,
  `addFallbackAmbient`) used whenever a model lane is disabled, saturated, or fails.
  Seeded `Random` keeps behavior reproducible.
- `SimAgent` holds an action queue (`Deque<SimAction>`), interpolated movement, and
  in-flight flags. One game tick = the unit of simulation; `secondsToTicks` ≈ 1.67
  ticks/sec. `enqueueFirst` can interrupt the current action (e.g. for speech).
- `DraynorLocation` defines authored named destinations;
  `ActivityType` enumerates what agents do (BANK_STAND, WOODCUT, FISH, IDLE, NAVIGATE,
  FOLLOW, EMOTE, SPEAK). `CuratedCast` is the built-in default roster; `CastState`/`AgentRecord`
  /`AgentProfile`/`AgentMemory` are the serialized persistent state.

**`agent/` — turns model output into queued actions.**
- `AgentModelRouter` is the async orchestrator. Two independent lanes (`ModelLane`
  ROUTINE vs SOCIAL) each have their own provider/model config. It enforces a
  `maxConcurrentRequests` reservation (`inFlight` CAS), uses a `generation` counter to
  drop stale responses after `stop()`, and always falls back to the engine's
  deterministic behavior on failure/empty output. Responses are applied back on the
  client thread via `clientThread.invoke`.
- `AgentSkillRegistry` is the tool surface exposed to the LLM: each `AgentSkill`
  (observe, navigate, bank_stand, woodcut, fish, follow_player, stop_following, idle,
  emote, speak, remember) emits a
  JSON tool schema and validates/clamps arguments before enqueuing a `SimAction`. **This
  is the trust boundary** — model output is never applied directly; it must go through a
  registered skill that bounds it.

**`llm/` — provider-agnostic HTTP.** `LlmHttpClient` builds an OpenAI-style
chat-completions request (works for both Ollama `/api/chat` and OpenRouter) and parses
`tool_calls` into `LlmToolCall`s. Ollama endpoints are **forced to loopback**
(`isLoopback`); OpenRouter is opt-in, strips game/account context, and is gated behind
`enableOpenRouter` with the third-party IP warning. Uses injected `OkHttpClient`/`Gson`
per AGENTS.md; `cancelAll()` cancels in-flight calls on teardown.

**`render/` — client-thread only.** `PuppetManager` maps each agent UUID to a
`RuneLiteObject`, lazily builds/caches base and tool-bearing activity models, interpolates
position between game ticks on `ClientTick`, and drives animations. `RuneSlopOverlay`
draws stacked native-style overhead chat and minimap dots.

**`persistence/`** — `CastRepository` debounce-saves `CastState` to
`.runelite/runeslop/cast-v1.json` on a single daemon scheduler with atomic-move writes;
corrupt files are moved aside and a curated cast is used.

## Conventions specific to this repo

- Keep `sim/` free of RuneLite-client and network dependencies so it stays unit-testable
  (see `SimulationEngineTest`). Push client/IO concerns into the
  plugin, `render/`, `llm/`, and `persistence/`.
- The fallback path is not optional polish — every LLM request must have a deterministic
  fallback so the cast keeps behaving when models are off/slow/failing.
- Never apply raw model output; add a new `AgentSkill` (validated + clamped) and register
  it instead.
- Respect the `generation`/`active` guards in `AgentModelRouter` and `populationVisible`
  in the plugin when adding async work — late callbacks must be dropped after teardown.
