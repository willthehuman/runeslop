package io.github.willthehuman.runeslop.render;

import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.AppearancePreset;
import io.github.willthehuman.runeslop.sim.DraynorLocation;
import io.github.willthehuman.runeslop.sim.FishingMethod;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import java.awt.Shape;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.AnimationController;
import net.runelite.api.Client;
import net.runelite.api.ItemComposition;
import net.runelite.api.Model;
import net.runelite.api.ModelData;
import net.runelite.api.NPCComposition;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.RuneLiteObject;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.NpcID;

@Slf4j
public class PuppetManager
{
	private static final int CYCLES_PER_GAME_TICK = 30;

	private final Client client;
	private final Map<UUID, Puppet> puppets = new HashMap<>();
	private final Set<Integer> failedModels = new HashSet<>();
	private final Set<Integer> failedToolModels = new HashSet<>();
	private final Set<Long> failedAnimations = new HashSet<>();

	@Inject
	public PuppetManager(Client client)
	{
		this.client = client;
	}

	public void activate(List<SimAgent> agents)
	{
		for (SimAgent agent : agents)
		{
			Puppet puppet = puppets.computeIfAbsent(agent.getProfile().getId(), ignored -> create(agent));
			if (puppet != null && puppet.modelReady && !puppet.object.isActive())
			{
				puppet.object.setActive(true);
			}
		}
	}

	public void onGameTick(List<SimAgent> agents)
	{
		for (SimAgent agent : agents)
		{
			Puppet puppet = puppets.get(agent.getProfile().getId());
			if (puppet == null)
			{
				puppet = create(agent);
				if (puppet != null)
				{
					puppets.put(agent.getProfile().getId(), puppet);
				}
			}
			if (puppet == null)
			{
				continue;
			}

			int desiredNpcId = baseNpcId(agent);
			ToolModelSpec desiredTool = toolFor(agent);
			if (!puppet.modelReady || puppet.baseNpcId != desiredNpcId || puppet.tool != desiredTool)
			{
				Model desiredModel = buildAgentModel(agent, desiredNpcId, desiredTool);
				if (desiredModel != null)
				{
					puppet.object.setModel(desiredModel);
					puppet.baseNpcId = desiredNpcId;
					puppet.tool = desiredTool;
					puppet.modelReady = true;
					puppet.animationId = Integer.MIN_VALUE;
				}
			}
			if (puppet.modelReady && !puppet.object.isActive())
			{
				puppet.object.setActive(true);
			}

			WorldPoint next = agent.getPosition();
			if (!next.equals(puppet.target))
			{
				puppet.source = puppet.target;
				puppet.target = next;
				puppet.moveStartCycle = client.getGameCycle();
				puppet.object.setOrientation(orientation(puppet.source, puppet.target));
			}
			else
			{
				// Standing still: face the resource/booth for the current activity so puppets
				// aren't chopping or fishing while looking the wrong way.
				WorldPoint facing = facingFor(agent);
				if (facing != null && !facing.equals(next))
				{
					puppet.object.setOrientation(orientation(next, facing));
				}
			}
			setAnimation(puppet, agent);
		}
		onClientTick();
	}

	public void onClientTick()
	{
		if (client.getTopLevelWorldView() == null)
		{
			return;
		}
		for (Puppet puppet : puppets.values())
		{
			if (!puppet.modelReady || !puppet.object.isActive())
			{
				continue;
			}
			LocalPoint from = LocalPoint.fromWorld(client.getTopLevelWorldView(), puppet.source);
			LocalPoint to = LocalPoint.fromWorld(client.getTopLevelWorldView(), puppet.target);
			if (from == null || to == null)
			{
				continue;
			}
			double progress = Math.min(1.0, Math.max(0.0,
				(client.getGameCycle() - puppet.moveStartCycle) / (double) CYCLES_PER_GAME_TICK));
			int x = (int) Math.round(from.getX() + (to.getX() - from.getX()) * progress);
			int y = (int) Math.round(from.getY() + (to.getY() - from.getY()) * progress);
			puppet.object.setLocation(new LocalPoint(x, y, client.getTopLevelWorldView()), 0);
		}
	}

	public void deactivate()
	{
		for (Puppet puppet : puppets.values())
		{
			puppet.object.setActive(false);
		}
		puppets.clear();
		failedModels.clear();
		failedToolModels.clear();
		failedAnimations.clear();
	}

	private Puppet create(SimAgent agent)
	{
		if (client.getTopLevelWorldView() == null)
		{
			return null;
		}
		LocalPoint point = LocalPoint.fromWorld(client.getTopLevelWorldView(), agent.getPosition());
		if (point == null)
		{
			return null;
		}
		RuneLiteObject object = client.createRuneLiteObject();
		int baseNpcId = baseNpcId(agent);
		ToolModelSpec tool = toolFor(agent);
		Model model = buildAgentModel(agent, baseNpcId, tool);
		if (model == null && baseNpcId != NpcID.MAN)
		{
			baseNpcId = NpcID.MAN;
			model = buildAgentModel(agent, baseNpcId, tool);
		}
		if (model != null)
		{
			object.setModel(model);
		}
		object.setLocation(point, 0);
		object.setOrientation(0);
		object.setRadius(60);
		object.setDrawFrontTilesFirst(true);
		return new Puppet(object, agent.getPosition(), client.getGameCycle(), model != null, baseNpcId, tool);
	}

	private Model buildAgentModel(SimAgent agent, int npcId, ToolModelSpec tool)
	{
		ModelData body = buildNpcModelData(npcId);
		if (body == null)
		{
			if (failedModels.add(npcId))
			{
				log.debug("Unable to load puppet body model for npc {}", npcId);
			}
			return null;
		}

		ModelData combined = body;
		if (tool != ToolModelSpec.NONE)
		{
			AppearancePreset preset = agent.getProfile().getAppearance();
			AppearancePreset.BodyType bodyType = preset == null
				? AppearancePreset.BodyType.MALE : preset.getBodyType();
			ModelData equipment = buildToolModelData(tool, bodyType);
			if (equipment != null)
			{
				int toolModelId = tool.modelId(bodyType);
				try
				{
					ModelData merged = client.mergeModels(body, equipment);
					if (merged == null)
					{
						throw new IllegalStateException("client returned no merged model");
					}
					combined = detach(merged);
				}
				catch (RuntimeException ex)
				{
					if (failedToolModels.add(toolModelId))
					{
						log.debug("Unable to merge worn tool model {} for {}; using body only",
							toolModelId, tool, ex);
					}
				}
			}
		}
		return combined.light();
	}

	private ModelData buildNpcModelData(int npcId)
	{
		try
		{
			NPCComposition composition = client.getNpcDefinition(npcId);
			if (composition == null)
			{
				return null;
			}
			int[] ids = composition.getModels();
			if ((ids == null || ids.length == 0) && composition.getConfigs() != null)
			{
				// Impostor/transform NPCs carry their real models on a child composition.
				NPCComposition transformed = composition.transform();
				if (transformed != null)
				{
					composition = transformed;
					ids = composition.getModels();
				}
			}
			if (ids == null || ids.length == 0)
			{
				return null;
			}
			ModelData[] pieces = new ModelData[ids.length];
			for (int i = 0; i < ids.length; i++)
			{
				pieces[i] = client.loadModelData(ids[i]);
				if (pieces[i] == null)
				{
					return null;
				}
			}
			ModelData merged = pieces.length == 1 ? pieces[0] : client.mergeModels(pieces);
			// Detach the geometry/colours from the shared scene buffers so each puppet owns its
			// mesh; without this the lit model aliases the client's temporary render buffers and
			// the puppet flickers into nearby players/NPCs as the scene re-renders.
			ModelData data = detach(merged);
			short[] find = composition.getColorToReplace();
			short[] replace = composition.getColorToReplaceWith();
			if (find != null && replace != null)
			{
				for (int i = 0; i < Math.min(find.length, replace.length); i++)
				{
					data.recolor(find[i], replace[i]);
				}
			}
			return data;
		}
		catch (RuntimeException ex)
		{
			log.debug("Unable to construct puppet model for npc {}", npcId, ex);
			return null;
		}
	}

	private ModelData buildToolModelData(ToolModelSpec tool, AppearancePreset.BodyType bodyType)
	{
		int modelId = tool.modelId(bodyType);
		if (failedToolModels.contains(modelId))
		{
			return null;
		}
		try
		{
			ModelData loaded = client.loadModelData(modelId);
			if (!tool.isCompatible(loaded))
			{
				if (failedToolModels.add(modelId))
				{
					log.debug("Worn tool model {} for {} failed its cache fingerprint; using body only",
						modelId, tool);
				}
				return null;
			}

			ModelData data = detach(loaded);
			int yOffset = tool.yOffset(bodyType);
			if (yOffset != 0)
			{
				data.translate(0, yOffset, 0);
			}
			ItemComposition item = client.getItemDefinition(tool.getItemId());
			if (item != null)
			{
				applyRecolors(data, item.getColorToReplace(), item.getColorToReplaceWith());
				applyRetextures(data, item.getTextureToReplace(), item.getTextureToReplaceWith());
			}
			return data;
		}
		catch (RuntimeException ex)
		{
			if (failedToolModels.add(modelId))
			{
				log.debug("Unable to construct worn tool model {} for {}; using body only", modelId, tool, ex);
			}
			return null;
		}
	}

	private static ModelData detach(ModelData data)
	{
		ModelData detached = data.cloneVertices().cloneColors();
		if (detached.getFaceTextures() != null)
		{
			detached = detached.cloneTextures();
		}
		if (detached.getFaceTransparencies() != null)
		{
			detached = detached.cloneTransparencies();
		}
		return detached;
	}

	private static void applyRecolors(ModelData data, short[] find, short[] replace)
	{
		if (find != null && replace != null)
		{
			for (int i = 0; i < Math.min(find.length, replace.length); i++)
			{
				data.recolor(find[i], replace[i]);
			}
		}
	}

	private static void applyRetextures(ModelData data, short[] find, short[] replace)
	{
		if (find != null && replace != null)
		{
			for (int i = 0; i < Math.min(find.length, replace.length); i++)
			{
				data.retexture(find[i], replace[i]);
			}
		}
	}

	private void setAnimation(Puppet puppet, SimAgent agent)
	{
		int animation = animationFor(agent);
		long key = ((long) puppet.baseNpcId << 32) ^ (animation & 0xFFFFFFFFL);
		if (animation == puppet.animationId || !puppet.modelReady || failedAnimations.contains(key))
		{
			return;
		}
		try
		{
			AnimationController controller = new AnimationController(client, animation);
			controller.loop();
			puppet.object.setAnimationController(controller);
			puppet.animationId = animation;
		}
		catch (RuntimeException ex)
		{
			log.debug("Puppet animation {} was incompatible with its model", animation, ex);
			failedAnimations.add(key);
			puppet.object.setAnimationController(null);
			puppet.animationId = animation;
		}
	}

	static int animationFor(SimAgent agent)
	{
		SimAction action = agent.getCurrentAction();
		if (action == null)
		{
			return agent.getPosition().equals(agent.getPreviousPosition())
				? AnimationID.HUMAN_READY : AnimationID.HUMAN_WALK_F;
		}
		if (action.getType() == ActivityType.NAVIGATE)
		{
			return agent.getPosition().equals(agent.getPreviousPosition())
				? AnimationID.HUMAN_READY : AnimationID.HUMAN_WALK_F;
		}
		if (action.getType() == ActivityType.FOLLOW)
		{
			return agent.getPosition().equals(agent.getPreviousPosition())
				? AnimationID.HUMAN_READY : AnimationID.HUMAN_WALK_F;
		}
		if (action.getType() == ActivityType.WOODCUT)
		{
			return AnimationID.HUMAN_WOODCUTTING_STEEL_AXE;
		}
		if (action.getType() == ActivityType.FISH)
		{
			return action.getFishingMethod() == FishingMethod.ROD
				? AnimationID.HUMAN_FISHING_CASTING : AnimationID.HUMAN_SMALLNET;
		}
		if (action.getType() == ActivityType.EMOTE)
		{
			String emote = action.getText();
			if ("WAVE".equals(emote)) return AnimationID.EMOTE_WAVE;
			if ("LAUGH".equals(emote)) return AnimationID.EMOTE_LAUGH;
			if ("THINK".equals(emote)) return AnimationID.EMOTE_THINK;
			if ("CHEER".equals(emote)) return AnimationID.EMOTE_CHEER;
			if ("YES".equals(emote)) return AnimationID.EMOTE_YES;
			if ("NO".equals(emote)) return AnimationID.EMOTE_NO;
			if ("CLAP".equals(emote)) return AnimationID.EMOTE_CLAP;
			if ("DANCE".equals(emote)) return AnimationID.EMOTE_DANCE;
			if ("BOW".equals(emote)) return AnimationID.EMOTE_BOW;
			if ("SHRUG".equals(emote)) return AnimationID.EMOTE_SHRUG;
			if ("CRY".equals(emote)) return AnimationID.EMOTE_CRY;
		}
		return AnimationID.HUMAN_READY;
	}

	static ToolModelSpec toolFor(SimAgent agent)
	{
		SimAction action = agent.getCurrentAction();
		if (action != null && action.getType() == ActivityType.WOODCUT)
		{
			return ToolModelSpec.STEEL_AXE;
		}
		if (action != null && action.getType() == ActivityType.FISH)
		{
			return action.getFishingMethod() == FishingMethod.ROD
				? ToolModelSpec.FISHING_ROD : ToolModelSpec.SMALL_NET;
		}
		return ToolModelSpec.NONE;
	}

	static int baseNpcId(SimAgent agent)
	{
		AppearancePreset preset = agent.getProfile().getAppearance();
		return preset == null ? NpcID.MAN : preset.getNpcId();
	}

	public List<SimAgent> getHoveredAgents(List<SimAgent> agents, Point mouse)
	{
		WorldView worldView = client.getTopLevelWorldView();
		if (mouse == null || worldView == null)
		{
			return java.util.Collections.emptyList();
		}
		Set<WorldPoint> hoveredTiles = new LinkedHashSet<>();
		for (SimAgent agent : agents)
		{
			Puppet puppet = puppets.get(agent.getProfile().getId());
			if (puppet == null || !puppet.modelReady || !puppet.object.isActive())
			{
				continue;
			}
			Model model = puppet.object.getModel();
			if (model == null)
			{
				continue;
			}
			try
			{
				Shape clickbox = Perspective.getClickbox(client, worldView, model,
					puppet.object.getOrientation(), puppet.object.getX(), puppet.object.getY(), puppet.object.getZ());
				if (clickbox != null && clickbox.contains(mouse.getX(), mouse.getY()))
				{
					hoveredTiles.add(agent.getPosition());
				}
			}
			catch (RuntimeException ignored)
			{
				// A scene rebuild can invalidate the current transformed model for one client tick.
			}
		}
		return agentsOnTiles(agents, hoveredTiles);
	}

	static List<SimAgent> agentsOnTiles(List<SimAgent> agents, Set<WorldPoint> tiles)
	{
		List<SimAgent> matches = new ArrayList<>();
		for (SimAgent agent : agents)
		{
			if (tiles.contains(agent.getPosition()))
			{
				matches.add(agent);
			}
		}
		return matches;
	}

	public LocalPoint getLocalLocation(SimAgent agent)
	{
		Puppet puppet = agent == null ? null : puppets.get(agent.getProfile().getId());
		if (puppet != null && puppet.object.isActive())
		{
			return puppet.object.getLocation();
		}
		return client.getTopLevelWorldView() == null || agent == null ? null
			: LocalPoint.fromWorld(client.getTopLevelWorldView(), agent.getPosition());
	}

	private static WorldPoint facingFor(SimAgent agent)
	{
		SimAction action = agent.getCurrentAction();
		if (action == null)
		{
			return null;
		}
		ActivityType type = action.getType();
		if (type != ActivityType.WOODCUT && type != ActivityType.FISH && type != ActivityType.BANK_STAND)
		{
			return null;
		}
		DraynorLocation location = agent.getLocation();
		WorldPoint dynamic = agent.getActivityFacing();
		return dynamic != null ? dynamic : location == null ? null : location.getFacing();
	}

	private static int orientation(WorldPoint from, WorldPoint to)
	{
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		if (dx == 0 && dy == 0)
		{
			return 0;
		}
		return ((int) Math.round(Math.atan2(-dx, -dy) * 1024.0 / Math.PI)) & 2047;
	}

	private static final class Puppet
	{
		private final RuneLiteObject object;
		private WorldPoint source;
		private WorldPoint target;
		private int moveStartCycle;
		private int animationId = Integer.MIN_VALUE;
		private boolean modelReady;
		private int baseNpcId;
		private ToolModelSpec tool;

		private Puppet(RuneLiteObject object, WorldPoint point, int moveStartCycle, boolean modelReady,
			int baseNpcId, ToolModelSpec tool)
		{
			this.object = object;
			this.source = point;
			this.target = point;
			this.moveStartCycle = moveStartCycle;
			this.modelReady = modelReady;
			this.baseNpcId = baseNpcId;
			this.tool = tool;
		}
	}
}
