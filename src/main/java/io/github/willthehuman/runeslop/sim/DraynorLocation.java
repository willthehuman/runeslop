package io.github.willthehuman.runeslop.sim;

import net.runelite.api.coords.WorldPoint;

public enum DraynorLocation
{
	BANK_NORTH(3092, 3245),
	BANK_SOUTH(3092, 3242),
	BANK_DOOR(3093, 3239),
	CROSSROADS(3090, 3237),
	VILLAGE_SQUARE(3082, 3248),
	MARKET(3080, 3250),
	WILLOW_NORTH(3087, 3236),
	WILLOW_SOUTH(3086, 3231),
	FISHING_NORTH(3085, 3228),
	FISHING_SOUTH(3086, 3225);

	private final WorldPoint point;

	DraynorLocation(int x, int y)
	{
		this.point = new WorldPoint(x, y, 0);
	}

	public WorldPoint getPoint()
	{
		return point;
	}

	public boolean supports(ActivityType activity)
	{
		switch (activity)
		{
			case BANK_STAND:
				return this == BANK_NORTH || this == BANK_SOUTH;
			case WOODCUT:
				return this == WILLOW_NORTH || this == WILLOW_SOUTH;
			case FISH:
				return this == FISHING_NORTH || this == FISHING_SOUTH;
			default:
				return true;
		}
	}

	public static boolean isInZone(WorldPoint point)
	{
		return point != null && point.getPlane() == 0
			&& point.getX() >= 3076 && point.getX() <= 3102
			&& point.getY() >= 3221 && point.getY() <= 3256;
	}
}
