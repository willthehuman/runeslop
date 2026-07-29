package io.github.willthehuman.runeslop.sim;

import java.util.Collections;
import java.util.List;
import net.runelite.api.coords.WorldPoint;

public final class PathResult
{
	public enum Status
	{
		FOUND,
		UNAVAILABLE,
		UNREACHABLE
	}

	private final Status status;
	private final List<WorldPoint> path;

	private PathResult(Status status, List<WorldPoint> path)
	{
		this.status = status;
		this.path = path == null ? Collections.emptyList() : Collections.unmodifiableList(path);
	}

	public static PathResult found(List<WorldPoint> path)
	{
		return new PathResult(Status.FOUND, path);
	}

	public static PathResult unavailable()
	{
		return new PathResult(Status.UNAVAILABLE, Collections.emptyList());
	}

	public static PathResult unreachable()
	{
		return new PathResult(Status.UNREACHABLE, Collections.emptyList());
	}

	public Status getStatus()
	{
		return status;
	}

	public List<WorldPoint> getPath()
	{
		return path;
	}

	public boolean isFound()
	{
		return status == Status.FOUND;
	}
}
