package io.github.willthehuman.runeslop.sim;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class CuratedCast
{
	private CuratedCast()
	{
	}

	public static CastState create()
	{
		List<AgentRecord> cast = new ArrayList<>();
		cast.add(agent("BankTax", "Dry, suspicious of every financial claim, secretly generous.", "Become Draynor's least helpful economist.", AppearancePreset.BANKER_1, .48, .40, .86, .35, DraynorLocation.BANK_NORTH));
		cast.add(agent("Willowisp", "Dreamy woodcutter who assigns personalities to trees.", "Find the willow that understands them.", AppearancePreset.WOMAN_2, .63, .78, .70, .55, DraynorLocation.WILLOW_NORTH));
		cast.add(agent("BaitTaken", "Patient fisher with terrible puns and excellent timing.", "Catch something other than another boot.", AppearancePreset.MAN_3, .72, .54, .92, .62, DraynorLocation.FISHING_NORTH));
		cast.add(agent("Lvl3Thoughts", "Earnest newcomer who overthinks basic game mechanics.", "Complete an imaginary beginner checklist.", AppearancePreset.MAN, .81, .91, .35, .70, DraynorLocation.VILLAGE_SQUARE));
		cast.add(agent("GnomeAlone", "Confident merchant of products that do not exist.", "Close one completely unnecessary deal.", AppearancePreset.MAN_2, .88, .67, .42, .76, DraynorLocation.MARKET));
		cast.add(agent("AxeQuestion", "Literal-minded skiller who answers questions with questions.", "Obtain a philosophical woodcutting level.", AppearancePreset.WOMAN, .56, .83, .61, .47, DraynorLocation.WILLOW_SOUTH));
		cast.add(agent("NoXpWaste", "Efficiency obsessive who is currently doing nothing useful.", "Optimize bank standing beyond recognition.", AppearancePreset.MAN_4, .39, .49, .22, .31, DraynorLocation.BANK_SOUTH));
		cast.add(agent("MackerelCEO", "Treats the river like a volatile commodities exchange.", "Corner the small-net market.", AppearancePreset.BANKER_2, .77, .64, .58, .59, DraynorLocation.FISHING_SOUTH));
		cast.add(agent("DoorEnjoyer", "Easily delighted observer of doors, paths, and mundane events.", "See the bank door open at least once.", AppearancePreset.WOMAN_3, .69, .95, .80, .65, DraynorLocation.BANK_DOOR));
		cast.add(agent("BreadMain", "Relaxed role-player convinced bread is a character class.", "Represent bread mains with dignity.", AppearancePreset.MAN, .74, .60, .76, .60, DraynorLocation.VILLAGE_SQUARE));
		cast.add(agent("AFKButHere", "Often distracted, friendly when present, never explains absences.", "Return from being away without missing anything.", AppearancePreset.WOMAN_2, .52, .38, .96, .28, DraynorLocation.BANK_NORTH));
		cast.add(agent("SeaShanty2", "Dramatic bard with only one unfinished verse.", "Convince somebody the verse is nearly done.", AppearancePreset.MAN_2, .92, .75, .40, .82, DraynorLocation.FISHING_NORTH));
		return new CastState(cast);
	}

	private static AgentRecord agent(String name, String personality, String goal, AppearancePreset appearance,
		double sociability, double curiosity, double patience, double responseChance, DraynorLocation home)
	{
		UUID id = UUID.nameUUIDFromBytes(("runeslop:" + name).getBytes(StandardCharsets.UTF_8));
		return new AgentRecord(new AgentProfile(id, name, personality, goal, appearance,
			sociability, curiosity, patience, responseChance), home);
	}
}
