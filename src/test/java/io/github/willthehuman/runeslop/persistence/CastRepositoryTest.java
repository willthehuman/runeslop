package io.github.willthehuman.runeslop.persistence;

import com.google.gson.Gson;
import io.github.willthehuman.runeslop.sim.CastState;
import io.github.willthehuman.runeslop.sim.CuratedCast;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class CastRepositoryTest
{
	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private CastRepository repository()
	{
		return new CastRepository(new Gson(), runnable -> runnable.run(), folder.getRoot().toPath());
	}

	private Path stateFile()
	{
		return folder.getRoot().toPath().resolve("cast-v1.json");
	}

	@Test
	public void corruptSaveIsQuarantinedAndCuratedCastLoads() throws Exception
	{
		Files.write(stateFile(), "{{{ not json".getBytes(StandardCharsets.UTF_8));
		CastRepository repository = repository();
		repository.start();
		AtomicReference<CastState> loaded = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);
		repository.loadAsync(state ->
		{
			loaded.set(state);
			done.countDown();
		});

		assertTrue("load must complete", done.await(5, TimeUnit.SECONDS));
		repository.shutdown();

		assertNotNull(loaded.get());
		assertEquals("BankTax", loaded.get().getAgents().get(0).getProfile().getName());
		assertFalse(Files.exists(stateFile()));
		boolean quarantined = false;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder.getRoot().toPath(), "cast-v1.corrupt-*.json"))
		{
			for (Path ignored : stream)
			{
				quarantined = true;
			}
		}
		assertTrue("corrupt save must be preserved for inspection", quarantined);
	}

	@Test
	public void shutdownFlushesPendingSave() throws Exception
	{
		CastRepository repository = repository();
		repository.start();
		repository.saveDebounced(CuratedCast.create());

		repository.shutdown();

		assertTrue("shutdown must flush the pending debounced save", Files.exists(stateFile()));
	}

	@Test
	public void flushedFileRoundTrips() throws Exception
	{
		CastRepository repository = repository();
		repository.start();
		CastState state = CuratedCast.create();
		repository.saveDebounced(state);
		repository.shutdown();

		String json = new String(Files.readAllBytes(stateFile()), StandardCharsets.UTF_8);
		CastState parsed = new Gson().fromJson(json, CastState.class);
		assertEquals(state.getAgents().size(), parsed.getAgents().size());
		for (int i = 0; i < state.getAgents().size(); i++)
		{
			assertEquals(state.getAgents().get(i).getProfile().getName(), parsed.getAgents().get(i).getProfile().getName());
			assertEquals(state.getAgents().get(i).getHome(), parsed.getAgents().get(i).getHome());
		}
	}

	@Test
	public void debouncedSavesCoalesceToLatestState() throws Exception
	{
		CastRepository repository = repository();
		repository.start();
		CastState first = new CastState(CuratedCast.create().getAgents().subList(0, 1));
		CastState second = new CastState(CuratedCast.create().getAgents().subList(0, 2));
		repository.saveDebounced(first);
		repository.saveDebounced(second);
		repository.shutdown();

		String json = new String(Files.readAllBytes(stateFile()), StandardCharsets.UTF_8);
		CastState parsed = new Gson().fromJson(json, CastState.class);
		assertEquals(2, parsed.getAgents().size());
	}
}
