package io.github.willthehuman.runeslop.sim;

import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DraynorMapTest
{
	@Test
	public void routesStayContiguousAndReachDestination()
	{
		List<WorldPoint> path = DraynorMap.path(DraynorLocation.BANK_NORTH, DraynorLocation.FISHING_SOUTH);
		assertFalse(path.isEmpty());
		WorldPoint previous = DraynorLocation.BANK_NORTH.getPoint();
		for (WorldPoint point : path)
		{
			assertTrue(previous.distanceTo2D(point) <= 1);
			previous = point;
		}
		assertEquals(DraynorLocation.FISHING_SOUTH.getPoint(), path.get(path.size() - 1));
	}

	@Test
	public void zoneRejectsOtherPlanesAndFarTiles()
	{
		assertTrue(DraynorLocation.isInZone(DraynorLocation.BANK_NORTH.getPoint()));
		assertFalse(DraynorLocation.isInZone(new WorldPoint(3092, 3245, 1)));
		assertFalse(DraynorLocation.isInZone(new WorldPoint(3200, 3200, 0)));
	}
}
