package io.github.willthehuman.runeslop.render;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OverheadTextLayoutTest
{
	@Test
	public void stacksCollidingLinesUpward()
	{
		List<Rectangle> occupied = new ArrayList<>();
		Rectangle first = OverheadTextLayout.place(new Rectangle(100, 100, 80, 16), occupied, 2);
		occupied.add(first);
		Rectangle second = OverheadTextLayout.place(new Rectangle(110, 102, 80, 16), occupied, 2);

		assertFalse(first.intersects(second));
		assertTrue(second.y < first.y);
	}
}
