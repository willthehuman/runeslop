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
				if (intersectsPadded(placed, other, gap))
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

	private static boolean intersectsPadded(Rectangle placed, Rectangle other, int gap)
	{
		int paddedWidth = other.width + gap * 2;
		int paddedHeight = other.height + gap * 2;
		if (paddedWidth <= 0 || paddedHeight <= 0 || placed.width <= 0 || placed.height <= 0)
		{
			return false;
		}
		return placed.x < other.x - gap + paddedWidth
			&& other.x - gap < placed.x + placed.width
			&& placed.y < other.y - gap + paddedHeight
			&& other.y - gap < placed.y + placed.height;
	}
}
