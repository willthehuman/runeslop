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
	MAN(NpcID.MAN),
	MAN_2(NpcID.MAN2),
	MAN_3(NpcID.MAN3),
	MAN_4(NpcID.MAN4),
	WOMAN(NpcID.WOMAN),
	WOMAN_2(NpcID.WOMAN2),
	WOMAN_3(NpcID.WOMAN3),
	BANKER_1(NpcID.BANKER1),
	BANKER_2(NpcID.BANKER2);

	private final int npcId;

	AppearancePreset(int npcId)
	{
		this.npcId = npcId;
	}

	public int getNpcId()
	{
		return npcId;
	}
}
