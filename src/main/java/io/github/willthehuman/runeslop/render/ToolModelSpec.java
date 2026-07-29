package io.github.willthehuman.runeslop.render;

import io.github.willthehuman.runeslop.sim.AppearancePreset.BodyType;
import net.runelite.api.ModelData;
import net.runelite.api.gameval.ItemID;

/**
 * Cache-revision-sensitive worn tool models. RuneLite's public item API exposes inventory model
 * ids but not the skeleton-bound worn ids, so these values are deliberately isolated and
 * fingerprinted. A mismatch must fall back to the agent's body-only model.
 */
enum ToolModelSpec
{
	NONE(-1, -1, -1, 0, 0, 0, 0),
	STEEL_AXE(ItemID.STEEL_AXE, 510, 510, 0, 6, 27, 40),
	FISHING_ROD(ItemID.FISHING_ROD, 562, 42643, 0, 0, 45, 82),
	SMALL_NET(ItemID.NET, 551, 551, 0, 6, 12, 24);

	private final int itemId;
	private final int maleModelId;
	private final int femaleModelId;
	private final int maleYOffset;
	private final int femaleYOffset;
	private final int expectedVertices;
	private final int expectedFaces;

	ToolModelSpec(int itemId, int maleModelId, int femaleModelId, int maleYOffset,
		int femaleYOffset, int expectedVertices, int expectedFaces)
	{
		this.itemId = itemId;
		this.maleModelId = maleModelId;
		this.femaleModelId = femaleModelId;
		this.maleYOffset = maleYOffset;
		this.femaleYOffset = femaleYOffset;
		this.expectedVertices = expectedVertices;
		this.expectedFaces = expectedFaces;
	}

	int getItemId()
	{
		return itemId;
	}

	int modelId(BodyType bodyType)
	{
		return bodyType == BodyType.FEMALE ? femaleModelId : maleModelId;
	}

	int yOffset(BodyType bodyType)
	{
		return bodyType == BodyType.FEMALE ? femaleYOffset : maleYOffset;
	}

	boolean isCompatible(ModelData data)
	{
		return this == NONE || data != null
			&& data.getVerticesCount() == expectedVertices
			&& data.getFaceCount() == expectedFaces;
	}
}
