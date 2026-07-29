package io.github.willthehuman.runeslop;

import com.google.inject.Provides;
import io.github.willthehuman.runeslop.agent.AgentModelRouter;
import io.github.willthehuman.runeslop.agent.AgentSkillRegistry;
import io.github.willthehuman.runeslop.llm.LlmHttpClient;
import io.github.willthehuman.runeslop.persistence.CastRepository;
import io.github.willthehuman.runeslop.render.PuppetManager;
import io.github.willthehuman.runeslop.render.RuneSlopOverlay;
import io.github.willthehuman.runeslop.sim.CastState;
import io.github.willthehuman.runeslop.sim.ConversationTurnRequest;
import io.github.willthehuman.runeslop.sim.DraynorLocation;
import io.github.willthehuman.runeslop.sim.GridPathfinder;
import io.github.willthehuman.runeslop.sim.SimAgent;
import io.github.willthehuman.runeslop.sim.SimulationEngine;
import io.github.willthehuman.runeslop.sim.SimulationListener;
import io.github.willthehuman.runeslop.sim.SocialRequestStatus;
import io.github.willthehuman.runeslop.sim.WorldSnapshot;
import io.github.willthehuman.runeslop.world.ClientCollisionMap;
import io.github.willthehuman.runeslop.world.SceneResourceTracker;
import java.util.Collections;
import java.util.List;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.MenuAction;
import net.runelite.api.Player;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GameObjectDespawned;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.events.NpcChanged;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.PostMenuSort;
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
	private GridPathfinder resourcePathfinder;
	private SceneResourceTracker resourceTracker;
	private boolean loaded;
	private boolean populationVisible;

	@Override
	protected void startUp()
	{
		log.debug("RuneSlop starting");
		loaded = false;
		populationVisible = false;
		engine = new SimulationEngine(this, config::actionQueueLimit, config::planningHorizon,
			config::memoryFactLimit, config::socialRadius, config::socialCooldown,
			config::ambientConversationLines, System::currentTimeMillis, 0x52554E45534C4F50L);
		ClientCollisionMap collisionMap = new ClientCollisionMap(client);
		resourcePathfinder = new GridPathfinder(collisionMap);
		resourceTracker = new SceneResourceTracker(client, collisionMap, resourcePathfinder);
		engine.setResourceLocator(resourceTracker);
		engine.setPathfinder(resourcePathfinder);
		modelRouter = new AgentModelRouter(config, clientThread::invoke, llmHttpClient,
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
		SimulationEngine engineRef = engine;
		SceneResourceTracker trackerRef = resourceTracker;
		clientThread.invoke(() ->
		{
			if (engineRef != null)
			{
				engineRef.cancelConversation();
			}
			if (trackerRef != null)
			{
				trackerRef.clear();
			}
		});
		clientThread.invoke(puppetManager::deactivate);
		overlayManager.remove(overlay);
		castRepository.shutdown();
		modelRouter = null;
		resourceTracker = null;
		resourcePathfinder = null;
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
		engine.setWorldSnapshot(config.liveWorldContext() ? captureWorldSnapshot() : WorldSnapshot.empty());
		Player localPlayer = client.getLocalPlayer();
		engine.setLocalPlayerPosition(localPlayer == null ? null : localPlayer.getWorldLocation());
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
	public void onPostMenuSort(PostMenuSort event)
	{
		if (!populationVisible || engine == null)
		{
			return;
		}
		for (SimAgent agent : puppetManager.getHoveredAgents(engine.getAgents(), client.getMouseCanvasPosition()))
		{
			String name = agent.getProfile().getName();
			client.createMenuEntry(-1)
				.setOption("Examine")
				.setTarget("<col=00ffff>" + name)
				.setType(MenuAction.RUNELITE_LOW_PRIORITY)
				.onClick(entry -> client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					name + " is a simulated RuneSlop agent.", null));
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
		if (resourceTracker != null)
		{
			if (event.getGameState() == GameState.LOADING)
			{
				resourceTracker.clear();
			}
			else if (event.getGameState() == GameState.LOGGED_IN)
			{
				resourceTracker.seed();
			}
		}
		if (event.getGameState() != GameState.LOGGED_IN && populationVisible)
		{
			hidePopulation();
		}
	}

	@Subscribe
	public void onGameObjectSpawned(GameObjectSpawned event)
	{
		if (resourceTracker != null)
		{
			resourceTracker.addObject(event.getGameObject());
		}
	}

	@Subscribe
	public void onGameObjectDespawned(GameObjectDespawned event)
	{
		if (resourceTracker != null)
		{
			resourceTracker.removeObject(event.getGameObject());
		}
	}

	@Subscribe
	public void onNpcSpawned(NpcSpawned event)
	{
		if (resourceTracker != null)
		{
			resourceTracker.addNpc(event.getNpc());
		}
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event)
	{
		if (resourceTracker != null)
		{
			resourceTracker.removeNpc(event.getNpc());
		}
	}

	@Subscribe
	public void onNpcChanged(NpcChanged event)
	{
		if (resourceTracker != null)
		{
			resourceTracker.changeNpc(event.getNpc());
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!RuneSlopConfig.GROUP.equals(event.getGroup()))
		{
			return;
		}
		clientThread.invoke(() ->
		{
			if (!loaded || engine == null)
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
		});
	}

	private WorldSnapshot captureWorldSnapshot()
	{
		Player local = client.getLocalPlayer();
		List<Player> players = client.getPlayers();
		if (players == null)
		{
			return WorldSnapshot.empty();
		}
		int nearby = 0;
		for (Player player : players)
		{
			if (player == null || player == local)
			{
				continue;
			}
			if (DraynorLocation.isInZone(player.getWorldLocation()))
			{
				nearby++;
			}
		}
		return new WorldSnapshot(nearby);
	}

	private void refreshPopulationVisibility()
	{
		Player local = client.getLocalPlayer();
		boolean shouldShow = loaded && !config.paused() && client.getGameState() == GameState.LOGGED_IN
			&& local != null && DraynorLocation.isInZone(local.getWorldLocation());
		if (shouldShow && !populationVisible)
		{
			if (resourceTracker != null)
			{
				resourceTracker.seed();
			}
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
		if (engine != null)
		{
			engine.cancelConversation();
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
	public void onSocialNeeded(SimAgent agent, String sanitizedPlayerMessage, boolean directRequest)
	{
		if (populationVisible && modelRouter != null)
		{
			modelRouter.requestSocial(agent, sanitizedPlayerMessage, directRequest);
		}
	}

	@Override
	public SocialRequestStatus onAmbientTurnNeeded(ConversationTurnRequest request)
	{
		if (populationVisible && modelRouter != null)
		{
			return modelRouter.requestAmbientTurn(request);
		}
		return SocialRequestStatus.UNAVAILABLE;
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
