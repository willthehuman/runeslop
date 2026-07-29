package io.github.willthehuman.runeslop.sim;

import net.runelite.api.gameval.NpcID;

/**
 * Puppet appearance, expressed as a human NPC whose composition exposes direct models that the
 * render layer builds synchronously. These villager NPCs are known to render reliably; armoured
 * NPCs (paladin/knight/etc.) are mostly transform NPCs with no direct models, so they are not
 * used here. See the puppet-gear notes for why true player gear isn't reachable via the public API.
 */
public enum AppearancePreset
{
	MAN(NpcID.MAN, BodyType.MALE),
	MAN_2(NpcID.MAN2, BodyType.MALE),
	MAN_3(NpcID.MAN3, BodyType.MALE),
	MAN_4(NpcID.MAN4, BodyType.MALE),
	WOMAN(NpcID.WOMAN, BodyType.FEMALE),
	WOMAN_2(NpcID.WOMAN2, BodyType.FEMALE),
	WOMAN_3(NpcID.WOMAN3, BodyType.FEMALE),
	BANKER_1(NpcID.BANKER1, BodyType.MALE),
	BANKER_2(NpcID.BANKER2, BodyType.MALE);

	private final int npcId;
	private final BodyType bodyType;

	AppearancePreset(int npcId, BodyType bodyType)
	{
		this.npcId = npcId;
		this.bodyType = bodyType;
	}

	public int getNpcId()
	{
		return npcId;
	}

	public BodyType getBodyType()
	{
		return bodyType;
	}

	public enum BodyType
	{
		MALE,
		FEMALE
	}
}
