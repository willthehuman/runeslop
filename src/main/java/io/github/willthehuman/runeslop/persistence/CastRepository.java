package io.github.willthehuman.runeslop.persistence;

import com.google.gson.Gson;
import io.github.willthehuman.runeslop.sim.CastState;
import io.github.willthehuman.runeslop.sim.CuratedCast;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.RuneLite;
import net.runelite.client.callback.ClientThread;

@Slf4j
public class CastRepository
{
	private final Gson gson;
	private final Consumer<Runnable> clientInvoker;
	private final Path directory;
	private final Path stateFile;
	private ScheduledExecutorService executor;
	private ScheduledFuture<?> pendingSave;
	private volatile boolean active;
	private String pendingJson;

	@Inject
	public CastRepository(Gson gson, ClientThread clientThread)
	{
		this(gson, clientThread::invoke, RuneLite.RUNELITE_DIR.toPath().resolve("runeslop"));
	}

	CastRepository(Gson gson, Consumer<Runnable> clientInvoker, Path directory)
	{
		this.gson = gson;
		this.clientInvoker = clientInvoker;
		this.directory = directory;
		this.stateFile = directory.resolve("cast-v1.json");
	}

	public synchronized void start()
	{
		if (executor != null)
		{
			return;
		}
		active = true;
		executor = Executors.newSingleThreadScheduledExecutor(runnable ->
		{
			Thread thread = new Thread(runnable, "runeslop-cast-store");
			thread.setDaemon(true);
			return thread;
		});
	}

	public synchronized void loadAsync(Consumer<CastState> callback)
	{
		ScheduledExecutorService current = executor;
		if (current == null)
		{
			clientInvoker.accept(() -> callback.accept(CuratedCast.create()));
			return;
		}
		current.execute(() ->
		{
			CastState state = read();
			if (active)
			{
				clientInvoker.accept(() ->
				{
					if (active)
					{
						callback.accept(state);
					}
				});
			}
		});
	}

	public synchronized void saveDebounced(CastState state)
	{
		if (!active || executor == null || state == null)
		{
			return;
		}
		String json = gson.toJson(state);
		pendingJson = json;
		if (pendingSave != null)
		{
			pendingSave.cancel(false);
		}
		pendingSave = executor.schedule(() ->
		{
			write(json);
			synchronized (this)
			{
				if (pendingJson == json)
				{
					pendingJson = null;
				}
			}
		}, 2, TimeUnit.SECONDS);
	}

	public synchronized void shutdown()
	{
		active = false;
		if (pendingSave != null)
		{
			pendingSave.cancel(false);
			pendingSave = null;
		}
		if (pendingJson != null)
		{
			write(pendingJson);
			pendingJson = null;
		}
		if (executor != null)
		{
			executor.shutdownNow();
			executor = null;
		}
	}

	private CastState read()
	{
		if (!Files.exists(stateFile))
		{
			return CuratedCast.create();
		}
		try
		{
			String json = new String(Files.readAllBytes(stateFile), StandardCharsets.UTF_8);
			CastState state = gson.fromJson(json, CastState.class);
			if (state != null && state.isValid())
			{
				return state;
			}
			throw new IOException("Unsupported or empty cast state");
		}
		catch (IOException | RuntimeException ex)
		{
			log.debug("Unable to load RuneSlop cast state; using curated defaults", ex);
			moveCorruptState();
			return CuratedCast.create();
		}
	}

	private void write(String json)
	{
		Path temporary = directory.resolve("cast-v1.json.new");
		try
		{
			Files.createDirectories(directory);
			Files.write(temporary, json.getBytes(StandardCharsets.UTF_8));
			try
			{
				Files.move(temporary, stateFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			}
			catch (AtomicMoveNotSupportedException ex)
			{
				Files.move(temporary, stateFile, StandardCopyOption.REPLACE_EXISTING);
			}
		}
		catch (IOException ex)
		{
			try
			{
				Files.deleteIfExists(temporary);
			}
			catch (IOException ignored)
			{
			}
			log.debug("Unable to persist RuneSlop cast state", ex);
		}
	}

	private void moveCorruptState()
	{
		try
		{
			if (Files.exists(stateFile))
			{
				Files.move(stateFile, directory.resolve("cast-v1.corrupt-" + System.currentTimeMillis() + ".json"));
			}
		}
		catch (IOException ex)
		{
			log.debug("Unable to preserve corrupt RuneSlop cast state", ex);
		}
	}
}
