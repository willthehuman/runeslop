package io.github.willthehuman.runeslop.render;

import io.github.willthehuman.runeslop.sim.ActivityType;
import io.github.willthehuman.runeslop.sim.AppearancePreset;
import io.github.willthehuman.runeslop.sim.SimAction;
import io.github.willthehuman.runeslop.sim.SimAgent;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.AnimationController;
import net.runelite.api.Client;
import net.runelite.api.Model;
import net.runelite.api.ModelData;
import net.runelite.api.NPCComposition;
import net.runelite.api.RuneLiteObject;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.AnimationID;

@Slf4j
public class PuppetManager
{
	private static final int CYCLES_PER_GAME_TICK = 30;

	private final Client client;
	private final Map<UUID, Puppet> puppets = new HashMap<>();
	private final Map<AppearancePreset, Model> models = new EnumMap<>(AppearancePreset.class);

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

			if (!puppet.modelReady)
			{
				Model model = model(agent.getProfile().getAppearance());
				if (model != null)
				{
					puppet.object.setModel(model);
					puppet.modelReady = true;
					puppet.object.setActive(true);
				}
			}

			WorldPoint next = agent.getPosition();
			if (!next.equals(puppet.target))
			{
				puppet.source = puppet.target;
				puppet.target = next;
				puppet.moveStartCycle = client.getGameCycle();
				puppet.object.setOrientation(orientation(puppet.source, puppet.target));
			}
			setAnimation(puppet, agent.getCurrentAction());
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
		models.clear();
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
		Model model = model(agent.getProfile().getAppearance());
		if (model != null)
		{
			object.setModel(model);
		}
		object.setLocation(point, 0);
		object.setOrientation(0);
		object.setRadius(60);
		object.setDrawFrontTilesFirst(true);
		Puppet puppet = new Puppet(object, agent.getPosition(), client.getGameCycle(), model != null);
		if (model != null)
		{
			object.setActive(true);
		}
		return puppet;
	}

	private Model model(AppearancePreset preset)
	{
		Model cached = models.get(preset);
		if (cached != null)
		{
			return cached;
		}
		try
		{
			NPCComposition composition = client.getNpcDefinition(preset.getNpcId());
			int[] ids = composition.getModels();
			if (ids == null || ids.length == 0)
			{
				return fallbackModel();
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
			ModelData data = pieces.length == 1 ? pieces[0].shallowCopy() : client.mergeModels(pieces);
			short[] find = composition.getColorToReplace();
			short[] replace = composition.getColorToReplaceWith();
			if (find != null && replace != null)
			{
				data = data.cloneColors();
				for (int i = 0; i < Math.min(find.length, replace.length); i++)
				{
					data.recolor(find[i], replace[i]);
				}
			}
			Model model = data.light();
			models.put(preset, model);
			return model;
		}
		catch (RuntimeException ex)
		{
			log.debug("Unable to construct puppet model for {}", preset, ex);
			return fallbackModel();
		}
	}

	private Model fallbackModel()
	{
		return client.getLocalPlayer() == null ? null : client.getLocalPlayer().getModel();
	}

	private void setAnimation(Puppet puppet, SimAction action)
	{
		int animation = animationFor(action);
		if (animation == puppet.animationId || !puppet.modelReady)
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
			puppet.object.setAnimationController(null);
			puppet.animationId = -1;
		}
	}

	private static int animationFor(SimAction action)
	{
		if (action == null)
		{
			return AnimationID.HUMAN_READY;
		}
		if (action.getType() == ActivityType.NAVIGATE)
		{
			return AnimationID.HUMAN_WALK_F;
		}
		if (action.getType() == ActivityType.WOODCUT)
		{
			return AnimationID.HUMAN_WOODCUTTING_BRONZE_AXE;
		}
		if (action.getType() == ActivityType.FISH)
		{
			return AnimationID.HUMAN_FISH_ONSPOT;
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
		}
		return AnimationID.HUMAN_READY;
	}

	private static int orientation(WorldPoint from, WorldPoint to)
	{
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		if (dx == 0 && dy == 0)
		{
			return 0;
		}
		return ((int) Math.round(Math.atan2(dx, dy) * 1024.0 / Math.PI)) & 2047;
	}

	private static final class Puppet
	{
		private final RuneLiteObject object;
		private WorldPoint source;
		private WorldPoint target;
		private int moveStartCycle;
		private int animationId = Integer.MIN_VALUE;
		private boolean modelReady;

		private Puppet(RuneLiteObject object, WorldPoint point, int moveStartCycle, boolean modelReady)
		{
			this.object = object;
			this.source = point;
			this.target = point;
			this.moveStartCycle = moveStartCycle;
			this.modelReady = modelReady;
		}
	}
}
