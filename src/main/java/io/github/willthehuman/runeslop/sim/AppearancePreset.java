package io.github.willthehuman.runeslop.sim;

import net.runelite.api.gameval.NpcID;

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
