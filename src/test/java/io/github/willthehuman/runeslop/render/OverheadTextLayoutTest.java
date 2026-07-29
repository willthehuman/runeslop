package io.github.willthehuman.runeslop.render;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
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

	@Test
	public void leavesUnobstructedLineAtNaturalAnchor()
	{
		Rectangle placed = OverheadTextLayout.place(new Rectangle(50, 80, 60, 16), new ArrayList<>(), 2);

		assertEquals(50, placed.x);
		assertEquals(80, placed.y);
	}

	@Test
	public void cascadesThreeOverlappingLinesUpward()
	{
		List<Rectangle> occupied = new ArrayList<>();
		Rectangle first = OverheadTextLayout.place(new Rectangle(100, 100, 80, 16), occupied, 2);
		occupied.add(first);
		Rectangle second = OverheadTextLayout.place(new Rectangle(105, 101, 80, 16), occupied, 2);
		occupied.add(second);
		Rectangle third = OverheadTextLayout.place(new Rectangle(110, 102, 80, 16), occupied, 2);

		assertTrue(second.y < first.y);
		assertTrue(third.y < second.y);
		assertFalse(first.intersects(second));
		assertFalse(second.intersects(third));
		assertFalse(first.intersects(third));
	}
}
