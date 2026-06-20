package io.github.willthehuman.runeslop;

import com.google.inject.Provides;
import io.github.willthehuman.runeslop.agent.AgentModelRouter;
import io.github.willthehuman.runeslop.agent.AgentSkillRegistry;
import io.github.willthehuman.runeslop.llm.LlmHttpClient;
import io.github.willthehuman.runeslop.persistence.CastRepository;
import io.github.willthehuman.runeslop.render.PuppetManager;
import io.github.willthehuman.runeslop.render.RuneSlopOverlay;
import io.github.willthehuman.runeslop.sim.CastState;
import io.github.willthehuman.runeslop.sim.DraynorLocation;
import io.github.willthehuman.runeslop.sim.SimAgent;
import io.github.willthehuman.runeslop.sim.SimulationEngine;
import io.github.willthehuman.runeslop.sim.SimulationListener;
import java.util.Collections;
import java.util.List;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Player;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.Text;

@Slf4j
@PluginDescriptor(
	name = "RuneSlop",
	description = "Private client-side AI ghost players for Draynor Village",
	tags = {"ai", "simulation", "chat", "draynor"},
	enabledByDefault = false
)
public class RuneSlopPlugin extends Plugin implements SimulationListener
{
	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private RuneSlopConfig config;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private RuneSlopOverlay overlay;

	@Inject
	private PuppetManager puppetManager;

	@Inject
	private CastRepository castRepository;

	@Inject
	private LlmHttpClient llmHttpClient;

	private SimulationEngine engine;
	private AgentModelRouter modelRouter;
	private boolean loaded;
	private boolean populationVisible;

	@Override
	protected void startUp()
	{
		log.debug("RuneSlop starting");
		loaded = false;
		populationVisible = false;
		engine = new SimulationEngine(this, config::actionQueueLimit, config::planningHorizon,
			config::memoryFactLimit, 0x52554E45534C4F50L);
		modelRouter = new AgentModelRouter(config, clientThread, llmHttpClient,
			new AgentSkillRegistry(), engine, this::persistState);
		overlayManager.add(overlay);
		castRepository.start();
		castRepository.loadAsync(this::finishLoading);
	}

	@Override
	protected void shutDown()
	{
		log.debug("RuneSlop stopping");
		populationVisible = false;
		loaded = false;
		if (modelRouter != null)
		{
			modelRouter.stop();
		}
		puppetManager.deactivate();
		overlayManager.remove(overlay);
		castRepository.shutdown();
		modelRouter = null;
		engine = null;
	}

	private void finishLoading(CastState state)
	{
		if (engine == null)
		{
			return;
		}
		engine.load(state, config.population());
		loaded = true;
		refreshPopulationVisibility();
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		refreshPopulationVisibility();
		if (!populationVisible || engine == null)
		{
			return;
		}
		engine.tick();
		puppetManager.onGameTick(engine.getAgents());
	}

	@Subscribe
	public void onClientTick(ClientTick event)
	{
		if (populationVisible)
		{
			puppetManager.onClientTick();
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (!populationVisible || engine == null || event.getType() != ChatMessageType.PUBLICCHAT)
		{
			return;
		}
		Player localPlayer = client.getLocalPlayer();
		if (localPlayer == null || localPlayer.getName() == null)
		{
			return;
		}
		String sender = Text.removeTags(event.getName() == null ? "" : event.getName());
		if (!localPlayer.getName().equalsIgnoreCase(sender))
		{
			return;
		}
		engine.handleLocalChat(event.getMessage(), localPlayer.getWorldLocation(), config.socialRadius(),
			config.responseChance() / 100.0, config.socialCooldown() * 1_000L, System.currentTimeMillis());
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() != GameState.LOGGED_IN && populationVisible)
		{
			hidePopulation();
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!RuneSlopConfig.GROUP.equals(event.getGroup()) || !loaded || engine == null)
		{
			return;
		}
		if ("population".equals(event.getKey()))
		{
			boolean wasVisible = populationVisible;
			if (wasVisible)
			{
				hidePopulation();
			}
			engine.load(engine.getCastState(), config.population());
		}
		refreshPopulationVisibility();
	}

	private void refreshPopulationVisibility()
	{
		Player local = client.getLocalPlayer();
		boolean shouldShow = loaded && !config.paused() && client.getGameState() == GameState.LOGGED_IN
			&& local != null && DraynorLocation.isInZone(local.getWorldLocation());
		if (shouldShow && !populationVisible)
		{
			populationVisible = true;
			modelRouter.start();
			puppetManager.activate(engine.getAgents());
		}
		else if (!shouldShow && populationVisible)
		{
			hidePopulation();
		}
	}

	private void hidePopulation()
	{
		populationVisible = false;
		if (modelRouter != null)
		{
			modelRouter.stop();
		}
		puppetManager.deactivate();
	}

	@Override
	public void onSpeech(SimAgent agent, String message)
	{
		if (!populationVisible || message == null || message.isEmpty())
		{
			return;
		}
		if (config.chatboxLines())
		{
			String name = agent.getProfile().getName() + (config.simulatedMarker() ? " [sim]" : "");
			client.addChatMessage(ChatMessageType.PUBLICCHAT, name, message, null);
		}
		persistState();
	}

	@Override
	public void onRoutineNeeded(SimAgent agent)
	{
		if (populationVisible && modelRouter != null)
		{
			modelRouter.requestRoutine(agent);
		}
	}

	@Override
	public void onSocialNeeded(SimAgent agent, String sanitizedPlayerMessage)
	{
		if (populationVisible && modelRouter != null)
		{
			modelRouter.requestSocial(agent, sanitizedPlayerMessage);
		}
	}

	@Override
	public void onAmbientSocialNeeded(SimAgent speaker, SimAgent listener)
	{
		if (populationVisible && modelRouter != null)
		{
			modelRouter.requestAmbient(speaker, listener);
		}
	}

	private void persistState()
	{
		if (engine != null)
		{
			castRepository.saveDebounced(engine.getCastState());
		}
	}

	public boolean isPopulationVisible()
	{
		return populationVisible;
	}

	public List<SimAgent> getVisibleAgents()
	{
		return populationVisible && engine != null ? engine.getAgents() : Collections.emptyList();
	}

	@Provides
	RuneSlopConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(RuneSlopConfig.class);
	}
}
