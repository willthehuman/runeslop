package io.github.willthehuman.runeslop.render;

import java.awt.Rectangle;
import java.util.List;

final class OverheadTextLayout
{
	private OverheadTextLayout()
	{
	}

	static Rectangle place(Rectangle desired, List<Rectangle> occupied, int gap)
	{
		Rectangle placed = new Rectangle(desired);
		boolean moved;
		do
		{
			moved = false;
			for (Rectangle other : occupied)
			{
				Rectangle padded = new Rectangle(other.x - gap, other.y - gap,
					other.width + gap * 2, other.height + gap * 2);
				if (placed.intersects(padded))
				{
					placed.y = other.y - gap - placed.height;
					moved = true;
					break;
				}
			}
		}
		while (moved);
		return placed;
	}
}
