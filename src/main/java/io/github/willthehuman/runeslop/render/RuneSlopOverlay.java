package io.github.willthehuman.runeslop.render;

import io.github.willthehuman.runeslop.RuneSlopConfig;
import io.github.willthehuman.runeslop.RuneSlopPlugin;
import io.github.willthehuman.runeslop.sim.SimAgent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;
import net.runelite.client.ui.FontManager;

public class RuneSlopOverlay extends Overlay
{
	private static final Color DOT_COLOR = new Color(90, 230, 235);
	private static final Color CHAT_COLOR = Color.YELLOW;
	private static final int CHAT_HEIGHT = 215;
	private static final int TEXT_GAP = 2;

	private final Client client;
	private final RuneSlopConfig config;
	private final RuneSlopPlugin plugin;
	private final PuppetManager puppetManager;

	@Inject
	public RuneSlopOverlay(Client client, RuneSlopConfig config, RuneSlopPlugin plugin,
		PuppetManager puppetManager)
	{
		this.client = client;
		this.config = config;
		this.plugin = plugin;
		this.puppetManager = puppetManager;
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

		List<SimAgent> agents = plugin.getVisibleAgents();
		Font previousFont = graphics.getFont();
		graphics.setFont(FontManager.getRunescapeBoldFont());
		FontMetrics metrics = graphics.getFontMetrics();
		List<SpeechAnchor> speechAnchors = new ArrayList<>();
		boolean overheadChat = config.overheadChat();
		boolean minimapDots = config.minimapDots();
		for (SimAgent agent : agents)
		{
			LocalPoint local = puppetManager.getLocalLocation(agent);
			if (local == null)
			{
				continue;
			}

			if (overheadChat && agent.getOverheadText() != null)
			{
				String speech = agent.getOverheadText();
				Point speechPoint = Perspective.getCanvasTextLocation(client, graphics, local, speech, CHAT_HEIGHT);
				if (speechPoint != null)
				{
					speechAnchors.add(new SpeechAnchor(speech, speechPoint));
				}
			}

			if (minimapDots)
			{
				Point minimap = Perspective.localToMinimap(client, local);
				if (minimap != null)
				{
					graphics.setColor(DOT_COLOR);
					graphics.fillOval(minimap.getX() - 2, minimap.getY() - 2, 4, 4);
				}
			}
		}

		List<Rectangle> occupied = new ArrayList<>();
		for (SpeechAnchor anchor : speechAnchors)
		{
			Rectangle desired = new Rectangle(anchor.point.getX(), anchor.point.getY() - metrics.getAscent(),
				metrics.stringWidth(anchor.text), metrics.getHeight());
			Rectangle placed = OverheadTextLayout.place(desired, occupied, TEXT_GAP);
			occupied.add(placed);
			OverlayUtil.renderTextLocation(graphics,
				new Point(placed.x, placed.y + metrics.getAscent()), anchor.text, CHAT_COLOR);
		}
		graphics.setFont(previousFont);
		return null;
	}

	private static final class SpeechAnchor
	{
		private final String text;
		private final Point point;

		private SpeechAnchor(String text, Point point)
		{
			this.text = text;
			this.point = point;
		}
	}
}
