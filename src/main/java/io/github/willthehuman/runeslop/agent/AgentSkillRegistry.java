package io.github.willthehuman.runeslop.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.willthehuman.runeslop.ModelLane;
import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.DraynorLocation;
import io.github.willthehuman.runeslop.sim.FishingMethod;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class AgentSkillRegistry
{
	private final Map<String, AgentSkill> skills = new LinkedHashMap<>();

	public AgentSkillRegistry()
	{
		register(new ObserveSkill());
		register(new NavigateSkill());
		register(new ActivitySkill("bank_stand", ActivityType.BANK_STAND, 10, 180));
		register(new ActivitySkill("woodcut", ActivityType.WOODCUT, 10, 180));
		register(new ActivitySkill("fish", ActivityType.FISH, 10, 180));
		register(new FollowSkill());
		register(new StopFollowingSkill());
		register(new IdleSkill());
		register(new EmoteSkill());
		register(new SpeakSkill());
		register(new RememberSkill());
	}

	private void register(AgentSkill skill)
	{
		skills.put(skill.getName(), skill);
	}

	public SkillResult apply(String name, SimAgent agent, JsonObject arguments, SkillContext context)
	{
		AgentSkill skill = skills.get(name == null ? "" : name.toLowerCase(Locale.ROOT));
		return skill == null
			? SkillResult.rejected("Unknown skill: " + name)
			: skill.apply(agent, arguments == null ? new JsonObject() : arguments, context);
	}

	public JsonArray toolSchemas()
	{
		return toolSchemas(null, false, true);
	}

	public JsonArray toolSchemas(ModelLane lane, boolean ambientConversation, boolean directRequest)
	{
		JsonArray result = new JsonArray();
		for (Map.Entry<String, AgentSkill> entry : skills.entrySet())
		{
			String name = entry.getKey();
			if (ambientConversation && !("speak".equals(name) || "remember".equals(name) || "emote".equals(name)))
			{
				continue;
			}
			if (!directRequest && ("follow_player".equals(name) || "stop_following".equals(name)))
			{
				continue;
			}
			result.add(entry.getValue().getToolSchema());
		}
		return result;
	}

	private abstract static class BaseSkill implements AgentSkill
	{
		private final String name;
		private final String description;
		private final JsonObject parameters;

		private BaseSkill(String name, String description, JsonObject parameters)
		{
			this.name = name;
			this.description = description;
			this.parameters = parameters;
		}

		@Override
		public String getName()
		{
			return name;
		}

		@Override
		public JsonObject getToolSchema()
		{
			JsonObject function = new JsonObject();
			function.addProperty("name", name);
			function.addProperty("description", description);
			function.add("parameters", parameters.deepCopy());
			JsonObject tool = new JsonObject();
			tool.addProperty("type", "function");
			tool.add("function", function);
			return tool;
		}
	}

	private static final class ObserveSkill extends BaseSkill
	{
		private ObserveSkill()
		{
			super("observe", "Inspect your own synthetic state and current Draynor location.", objectSchema());
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			String activity = agent.getCurrentAction() == null ? "none" : agent.getCurrentAction().getType().name();
			return SkillResult.accepted("location=" + agent.getLocation().name() + ", activity=" + activity
				+ ", queued=" + agent.getQueueSize());
		}
	}

	private static final class NavigateSkill extends BaseSkill
	{
		private NavigateSkill()
		{
			super("navigate", "Queue movement to an authored Draynor destination.", locationParameters(true));
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			DraynorLocation destination = parseLocation(arguments);
			if (destination == null)
			{
				return SkillResult.rejected("Invalid destination");
			}
			if (context.isDirectSocial())
			{
				agent.enqueueFirst(SimAction.navigate(destination), context.getQueueLimit());
			}
			else
			{
				agent.enqueue(SimAction.navigate(destination), context.getQueueLimit());
			}
			return SkillResult.accepted("Queued travel to " + destination.name());
		}
	}

	private static final class ActivitySkill extends BaseSkill
	{
		private final ActivityType activity;
		private final int minSeconds;
		private final int maxSeconds;

		private ActivitySkill(String name, ActivityType activity, int minSeconds, int maxSeconds)
		{
			super(name, "Queue a synthetic " + name.replace('_', ' ') + " activity.", activityParameters(activity));
			this.activity = activity;
			this.minSeconds = minSeconds;
			this.maxSeconds = maxSeconds;
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			DraynorLocation location = parseLocation(arguments);
			if (location == null || !location.supports(activity))
			{
				return SkillResult.rejected("Location does not support " + getName());
			}
			int seconds = clamp(integer(arguments, "duration_seconds", 45), minSeconds, maxSeconds);
			SimAction action = activity == ActivityType.FISH
				? SimAction.fish(location, secondsToTicks(seconds), parseFishingMethod(arguments))
				: SimAction.activity(activity, location, secondsToTicks(seconds));
			if (context.isDirectSocial())
			{
				agent.enqueueFirst(action, context.getQueueLimit());
				if (agent.getLocation() != location)
				{
					agent.enqueueFirst(SimAction.navigate(location), context.getQueueLimit());
				}
			}
			else
			{
				if (agent.getLocation() != location)
				{
					agent.enqueue(SimAction.navigate(location), context.getQueueLimit());
				}
				agent.enqueue(action, context.getQueueLimit());
			}
			return SkillResult.accepted("Queued " + getName() + " for " + seconds + " seconds");
		}
	}

	private static final class FollowSkill extends BaseSkill
	{
		private static final int FOLLOW_DURATION_TICKS = 200;

		private FollowSkill()
		{
			super("follow_player", "Follow the requesting player for up to two minutes. Use only after deciding to accept their request.", objectSchema());
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			if (!context.isDirectSocial())
			{
				return SkillResult.rejected("Following requires a direct player request");
			}
			agent.enqueueFirst(SimAction.follow(FOLLOW_DURATION_TICKS), context.getQueueLimit());
			return SkillResult.accepted("Started following player");
		}
	}

	private static final class StopFollowingSkill extends BaseSkill
	{
		private StopFollowingSkill()
		{
			super("stop_following", "Stop following the player immediately.", objectSchema());
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			if (!context.isDirectSocial())
			{
				return SkillResult.rejected("Stopping follow requires a direct player request");
			}
			agent.stopFollowing();
			return SkillResult.accepted("Stopped following player");
		}
	}

	private static final class IdleSkill extends BaseSkill
	{
		private IdleSkill()
		{
			super("idle", "Queue a short idle or bank-standing pause.", durationParameters(5, 120));
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			int seconds = clamp(integer(arguments, "duration_seconds", 20), 5, 120);
			SimAction action = SimAction.activity(ActivityType.IDLE, agent.getLocation(), secondsToTicks(seconds));
			if (context.isDirectSocial())
			{
				agent.enqueueFirst(action, context.getQueueLimit());
			}
			else
			{
				agent.enqueue(action, context.getQueueLimit());
			}
			return SkillResult.accepted("Queued idle for " + seconds + " seconds");
		}
	}

	private static final class EmoteSkill extends BaseSkill
	{
		private static final List<String> EMOTES =
			list("WAVE", "LAUGH", "THINK", "CHEER", "YES", "NO", "CLAP", "DANCE", "BOW", "SHRUG", "CRY");

		private EmoteSkill()
		{
			super("emote", "Play one cosmetic emote to react in character: WAVE to greet or say bye, "
				+ "LAUGH at a joke, CHEER or CLAP for good news or a level-up, DANCE to celebrate or mess around, "
				+ "YES or NO to agree or disagree, THINK or SHRUG when unsure, BOW to be polite, CRY to commiserate. "
				+ "Only emote when it genuinely fits the moment.", enumParameters("emote", EMOTES));
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			String emote = string(arguments, "emote").toUpperCase(Locale.ROOT);
			if (!EMOTES.contains(emote))
			{
				return SkillResult.rejected("Invalid emote");
			}
			SimAction action = SimAction.emote(emote);
			if (context.isDirectSocial() || context.getConversationId() > 0)
			{
				agent.enqueueFirst(action, context.getQueueLimit());
			}
			else
			{
				agent.enqueue(action, context.getQueueLimit());
			}
			return SkillResult.accepted("Queued emote " + emote);
		}
	}

	private static final class SpeakSkill extends BaseSkill
	{
		private SpeakSkill()
		{
			super("speak", "Say one short in-character line in the local simulation.", speakParameters());
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			String message = cleanText(string(arguments, "message"), 80);
			if (message.isEmpty())
			{
				return SkillResult.rejected("Message is empty");
			}
			if (!context.markSpeechQueued())
			{
				return SkillResult.rejected("Only one speech line is allowed per response");
			}
			String target = context.speechTarget(cleanText(string(arguments, "target"), 24));
			SimAction speech = context.getConversationId() > 0
				? SimAction.conversationSpeak(message, target, context.getConversationId())
				: SimAction.speak(message, target);
			if (speech.isConversationAction())
			{
				agent.enqueueConversationFirst(speech, context.getQueueLimit());
			}
			else
			{
				agent.enqueueFirst(speech, context.getQueueLimit());
			}
			return SkillResult.accepted("Queued speech");
		}
	}

	private static final class RememberSkill extends BaseSkill
	{
		private RememberSkill()
		{
			super("remember", "Store one compact synthetic fact for your future turns.", stringParameters("fact", 160));
		}

		@Override
		public SkillResult apply(SimAgent agent, JsonObject arguments, SkillContext context)
		{
			String fact = cleanText(string(arguments, "fact"), 160);
			if (fact.isEmpty())
			{
				return SkillResult.rejected("Fact is empty");
			}
			context.getEngine().remember(agent, fact);
			return SkillResult.accepted("Remembered");
		}
	}

	private static JsonObject objectSchema()
	{
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "object");
		schema.add("properties", new JsonObject());
		return schema;
	}

	private static JsonObject locationParameters(boolean required)
	{
		JsonObject properties = new JsonObject();
		properties.add("destination", enumProperty(locationNames()));
		return schema(properties, required ? list("destination") : Collections.emptyList());
	}

	private static JsonObject activityParameters(ActivityType activity)
	{
		JsonObject properties = new JsonObject();
		properties.add("destination", enumProperty(locationNames()));
		properties.add("duration_seconds", integerProperty(10, 180));
		if (activity == ActivityType.FISH)
		{
			properties.add("fishing_method", enumProperty(list("NET", "ROD")));
		}
		return schema(properties, list("destination", "duration_seconds"));
	}

	private static JsonObject durationParameters(int min, int max)
	{
		JsonObject properties = new JsonObject();
		properties.add("duration_seconds", integerProperty(min, max));
		return schema(properties, list("duration_seconds"));
	}

	private static JsonObject enumParameters(String name, List<String> values)
	{
		JsonObject properties = new JsonObject();
		properties.add(name, enumProperty(values));
		return schema(properties, list(name));
	}

	private static JsonObject speakParameters()
	{
		JsonObject properties = new JsonObject();
		properties.add("message", stringProperty(80));
		properties.add("target", stringProperty(24));
		return schema(properties, list("message"));
	}

	private static JsonObject stringParameters(String name, int max)
	{
		JsonObject properties = new JsonObject();
		properties.add(name, stringProperty(max));
		return schema(properties, list(name));
	}

	private static JsonObject schema(JsonObject properties, List<String> required)
	{
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "object");
		schema.add("properties", properties);
		JsonArray requiredArray = new JsonArray();
		for (String item : required)
		{
			requiredArray.add(item);
		}
		schema.add("required", requiredArray);
		schema.addProperty("additionalProperties", false);
		return schema;
	}

	private static JsonObject enumProperty(List<String> values)
	{
		JsonObject property = new JsonObject();
		property.addProperty("type", "string");
		JsonArray choices = new JsonArray();
		for (String value : values)
		{
			choices.add(value);
		}
		property.add("enum", choices);
		return property;
	}

	private static JsonObject integerProperty(int min, int max)
	{
		JsonObject property = new JsonObject();
		property.addProperty("type", "integer");
		property.addProperty("minimum", min);
		property.addProperty("maximum", max);
		return property;
	}

	private static JsonObject stringProperty(int max)
	{
		JsonObject property = new JsonObject();
		property.addProperty("type", "string");
		property.addProperty("maxLength", max);
		return property;
	}

	private static List<String> locationNames()
	{
		List<String> names = new ArrayList<>();
		for (DraynorLocation location : DraynorLocation.values())
		{
			names.add(location.name());
		}
		return names;
	}

	private static DraynorLocation parseLocation(JsonObject arguments)
	{
		String value = string(arguments, "destination");
		try
		{
			return DraynorLocation.valueOf(value.toUpperCase(Locale.ROOT));
		}
		catch (IllegalArgumentException ex)
		{
			return null;
		}
	}

	private static FishingMethod parseFishingMethod(JsonObject arguments)
	{
		try
		{
			String value = string(arguments, "fishing_method");
			return value.isEmpty() ? FishingMethod.NET : FishingMethod.valueOf(value.toUpperCase(Locale.ROOT));
		}
		catch (IllegalArgumentException ex)
		{
			return FishingMethod.NET;
		}
	}

	private static String string(JsonObject object, String name)
	{
		JsonElement element = object.get(name);
		return element == null || element.isJsonNull() || !element.isJsonPrimitive() ? "" : element.getAsString();
	}

	private static int integer(JsonObject object, String name, int fallback)
	{
		try
		{
			return object.has(name) ? object.get(name).getAsInt() : fallback;
		}
		catch (RuntimeException ex)
		{
			return fallback;
		}
	}

	private static int clamp(int value, int min, int max)
	{
		return Math.max(min, Math.min(max, value));
	}

	private static int secondsToTicks(int seconds)
	{
		return Math.max(1, (seconds * 5 + 2) / 3);
	}

	private static String cleanText(String text, int max)
	{
		String clean = text == null ? "" : text.replaceAll("<[^>]+>", "").replaceAll("[\\p{Cntrl}]", "").trim();
		return clean.length() <= max ? clean : clean.substring(0, max);
	}

	private static List<String> list(String... values)
	{
		List<String> list = new ArrayList<>();
		Collections.addAll(list, values);
		return Collections.unmodifiableList(list);
	}
}
