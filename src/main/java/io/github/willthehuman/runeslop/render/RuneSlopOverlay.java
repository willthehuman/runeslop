package io.github.willthehuman.runeslop.render;

import io.github.willthehuman.runeslop.RuneSlopConfig;
import io.github.willthehuman.runeslop.RuneSlopPlugin;
import io.github.willthehuman.runeslop.sim.SimAgent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

public class RuneSlopOverlay extends Overlay
{
	private static final Color NAME_COLOR = new Color(90, 230, 235);
	private static final Color CHAT_COLOR = Color.WHITE;

	private final Client client;
	private final RuneSlopConfig config;
	private final RuneSlopPlugin plugin;

	@Inject
	public RuneSlopOverlay(Client client, RuneSlopConfig config, RuneSlopPlugin plugin)
	{
		this.client = client;
		this.config = config;
		this.plugin = plugin;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
		setPriority(PRIORITY_MED);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!plugin.isPopulationVisible() || client.getTopLevelWorldView() == null)
		{
			return null;
		}

		for (SimAgent agent : plugin.getVisibleAgents())
		{
			LocalPoint local = LocalPoint.fromWorld(client.getTopLevelWorldView(), agent.getPosition());
			if (local == null)
			{
				continue;
			}

			if (config.overheadChat())
			{
				Point namePoint = Perspective.getCanvasTextLocation(client, graphics, local, agent.getProfile().getName(), 190);
				if (namePoint != null)
				{
					OverlayUtil.renderTextLocation(graphics, namePoint, agent.getProfile().getName(), NAME_COLOR);
				}
				String speech = agent.getOverheadText();
				if (speech != null)
				{
					Point speechPoint = Perspective.getCanvasTextLocation(client, graphics, local, speech, 215);
					if (speechPoint != null)
					{
						OverlayUtil.renderTextLocation(graphics, speechPoint, speech, CHAT_COLOR);
					}
				}
			}

			if (config.minimapDots())
			{
				Point minimap = Perspective.localToMinimap(client, local);
				if (minimap != null)
				{
					graphics.setColor(NAME_COLOR);
					graphics.fillOval(minimap.getX() - 2, minimap.getY() - 2, 4, 4);
				}
			}
		}
		return null;
	}
}
