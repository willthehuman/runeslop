package io.github.willthehuman.runeslop.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class AgentMemory
{
	private String summary = "";
	private List<String> facts = new ArrayList<>();

	public String getSummary()
	{
		return summary;
	}

	public void setSummary(String summary)
	{
		this.summary = summary == null ? "" : truncate(summary, 500);
	}

	public List<String> getFacts()
	{
		return Collections.unmodifiableList(facts);
	}

	public void addFact(String fact, int limit)
	{
		if (fact == null || fact.trim().isEmpty())
		{
			return;
		}

		facts.add(truncate(fact.trim(), 160));
		while (facts.size() > limit)
		{
			facts.remove(0);
		}
	}

	private static String truncate(String value, int limit)
	{
		return value.length() <= limit ? value : value.substring(0, limit);
	}
}
