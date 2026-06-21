package io.github.willthehuman.runeslop;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(RuneSlopConfig.GROUP)
public interface RuneSlopConfig extends Config
{
	String GROUP = "runeslop";
	String THIRD_PARTY_WARNING = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers";

	@ConfigSection(name = "Population", description = "Ghost-player population and presentation", position = 0)
	String populationSection = "population";

	@ConfigSection(name = "Routine model", description = "Model used to queue activities", position = 1)
	String routineSection = "routine";

	@ConfigSection(name = "Social model", description = "Model used to write conversation", position = 2)
	String socialSection = "social";

	@ConfigSection(name = "OpenRouter", description = "Optional third-party model provider", position = 3)
	String openRouterSection = "openrouter";

	@ConfigSection(name = "Advanced", description = "Agent cadence and safety limits", position = 4, closedByDefault = true)
	String advancedSection = "advanced";

	@ConfigItem(keyName = "paused", name = "Pause population", description = "Pause and hide the simulated cast", section = populationSection, position = 0)
	default boolean paused()
	{
		return false;
	}

	@Range(min = 1, max = 12)
	@ConfigItem(keyName = "population", name = "Population", description = "Maximum number of visible simulated players", section = populationSection, position = 1)
	default int population()
	{
		return 12;
	}

	@ConfigItem(keyName = "overheadChat", name = "Overhead chat", description = "Render native-style yellow dialogue over puppets", section = populationSection, position = 2)
	default boolean overheadChat()
	{
		return true;
	}

	@ConfigItem(keyName = "chatboxLines", name = "Chatbox lines", description = "Add simulated dialogue to the local chatbox", section = populationSection, position = 3)
	default boolean chatboxLines()
	{
		return true;
	}

	@ConfigItem(keyName = "simulatedMarker", name = "Show [sim] marker", description = "Mark synthetic chatbox lines", section = populationSection, position = 4)
	default boolean simulatedMarker()
	{
		return true;
	}

	@ConfigItem(keyName = "minimapDots", name = "Minimap dots", description = "Render small cyan dots for visible puppets", section = populationSection, position = 5)
	default boolean minimapDots()
	{
		return true;
	}

	@Range(min = 2, max = 24)
	@ConfigItem(keyName = "socialRadius", name = "Social radius", description = "Maximum distance in tiles for responses", section = populationSection, position = 6)
	default int socialRadius()
	{
		return 12;
	}

	@ConfigItem(keyName = "collisionAwarePathing", name = "Collision-aware pathing", description = "Route puppets around real walls and water using live collision data", section = populationSection, position = 8)
	default boolean collisionAwarePathing()
	{
		return true;
	}

	@ConfigItem(keyName = "liveWorldContext", name = "Live world context", description = "Let local (Ollama) puppets react to live data such as nearby real players; never sent to OpenRouter", section = populationSection, position = 9)
	default boolean liveWorldContext()
	{
		return true;
	}

	@Range(min = 0, max = 200)
	@Units(Units.PERCENT)
	@ConfigItem(keyName = "responseChance", name = "Response chance", description = "Multiplier applied to personality response chances", section = populationSection, position = 7)
	default int responseChance()
	{
		return 100;
	}

	@ConfigItem(keyName = "routineProvider", name = "Provider", description = "Provider for activity planning", section = routineSection, position = 0)
	default ModelProvider routineProvider()
	{
		return ModelProvider.OLLAMA;
	}

	@ConfigItem(keyName = "routineModel", name = "Model", description = "Tool-capable model name", section = routineSection, position = 1)
	default String routineModel()
	{
		return "qwen3:4b";
	}

	@ConfigItem(keyName = "socialProvider", name = "Provider", description = "Provider for conversation", section = socialSection, position = 0)
	default ModelProvider socialProvider()
	{
		return ModelProvider.OLLAMA;
	}

	@ConfigItem(keyName = "socialModel", name = "Model", description = "Conversational model name", section = socialSection, position = 1)
	default String socialModel()
	{
		return "qwen3:4b";
	}

	@Range(min = 1, max = 4)
	@ConfigItem(keyName = "ambientConversationLines", name = "Conversation lines", description = "Total lines in an ambient agent conversation, including the opener; 1 disables replies", section = socialSection, position = 2)
	default int ambientConversationLines()
	{
		return 3;
	}

	@ConfigItem(keyName = "ollamaEndpoint", name = "Ollama endpoint", description = "Loopback Ollama base URL", section = routineSection, position = 2)
	default String ollamaEndpoint()
	{
		return "http://127.0.0.1:11434";
	}

	@ConfigItem(keyName = "enableOpenRouter", name = "Enable OpenRouter", description = "Allow explicitly configured model lanes to use OpenRouter", warning = THIRD_PARTY_WARNING, section = openRouterSection, position = 0)
	default boolean enableOpenRouter()
	{
		return false;
	}

	@ConfigItem(keyName = "openRouterApiKey", name = "API key", description = "OPENROUTER_API_KEY takes precedence over this value", secret = true, section = openRouterSection, position = 1)
	default String openRouterApiKey()
	{
		return "";
	}

	@Range(min = 5, max = 120)
	@Units(Units.SECONDS)
	@ConfigItem(keyName = "requestTimeout", name = "Request timeout", description = "Timeout for model requests", section = advancedSection, position = 0)
	default int requestTimeout()
	{
		return 30;
	}

	@Range(min = 1, max = 4)
	@ConfigItem(keyName = "maxConcurrentRequests", name = "Concurrent requests", description = "Maximum model requests in flight", section = advancedSection, position = 1)
	default int maxConcurrentRequests()
	{
		return 2;
	}

	@Range(min = 3, max = 15)
	@Units(Units.MINUTES)
	@ConfigItem(keyName = "planningHorizon", name = "Planning horizon", description = "Target duration of each queued routine", section = advancedSection, position = 2)
	default int planningHorizon()
	{
		return 6;
	}

	@Range(min = 4, max = 60)
	@Units(Units.SECONDS)
	@ConfigItem(keyName = "socialCooldown", name = "Social cooldown", description = "Minimum time between replies from one agent", section = advancedSection, position = 3)
	default int socialCooldown()
	{
		return 10;
	}

	@Range(min = 4, max = 20)
	@ConfigItem(keyName = "actionQueueLimit", name = "Action queue limit", description = "Maximum queued actions per agent", section = advancedSection, position = 4)
	default int actionQueueLimit()
	{
		return 8;
	}

	@Range(min = 4, max = 40)
	@ConfigItem(keyName = "memoryFactLimit", name = "Memory fact limit", description = "Maximum compact memory facts per agent", section = advancedSection, position = 5)
	default int memoryFactLimit()
	{
		return 20;
	}
}
