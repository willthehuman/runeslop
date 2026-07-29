package io.github.willthehuman.runeslop;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

public class RuneSlopPluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(RuneSlopPlugin.class);
		RuneLite.main(args);
	}
}
