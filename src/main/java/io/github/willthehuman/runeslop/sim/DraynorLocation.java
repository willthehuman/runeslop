package io.github.willthehuman.runeslop.sim;

import net.runelite.api.coords.WorldPoint;

public enum DraynorLocation
{
	BANK_NORTH(3092, 3245, 3094, 3245),
	BANK_SOUTH(3092, 3242, 3094, 3242),
	BANK_DOOR(3093, 3239),
	CROSSROADS(3090, 3237),
	VILLAGE_SQUARE(3082, 3248),
	MARKET(3080, 3250),
	WILLOW_NORTH(3087, 3236, 3087, 3234),
	WILLOW_SOUTH(3086, 3231, 3084, 3232),
	FISHING_NORTH(3086, 3228, 3086, 3225),
	FISHING_SOUTH(3088, 3228, 3088, 3225);

	private final WorldPoint point;
	private final WorldPoint facing;

	DraynorLocation(int x, int y)
	{
		this(x, y, x, y);
	}

	DraynorLocation(int x, int y, int facingX, int facingY)
	{
		this.point = new WorldPoint(x, y, 0);
		this.facing = facingX == x && facingY == y ? null : new WorldPoint(facingX, facingY, 0);
	}

	public WorldPoint getPoint()
	{
		return point;
	}

	/**
	 * The tile a puppet should look toward while performing this location's activity (the
	 * fishing spot, willow tree, or bank booth), or {@code null} if no specific facing applies.
	 */
	public WorldPoint getFacing()
	{
		return facing;
	}

	public ActivityType resourceActivity()
	{
		if (this == BANK_NORTH || this == BANK_SOUTH)
		{
			return ActivityType.BANK_STAND;
		}
		if (this == WILLOW_NORTH || this == WILLOW_SOUTH)
		{
			return ActivityType.WOODCUT;
		}
		if (this == FISHING_NORTH || this == FISHING_SOUTH)
		{
			return ActivityType.FISH;
		}
		return null;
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
