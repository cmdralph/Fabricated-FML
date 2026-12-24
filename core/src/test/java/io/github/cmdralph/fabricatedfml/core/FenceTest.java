package io.github.cmdralph.fabricatedfml.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.Fence.Outcome;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.cache.UnlikeLastLaunch;

class FenceTest {
	private static final Fence.Limits SHORT = new Fence.Limits(Duration.ofMillis(300), Duration.ofSeconds(20), 1000);
	private final AtomicInteger made = new AtomicInteger();

	private <T> List<Outcome<T>> run(Fence fence, List<String> jars, Fence.Work<Integer, T> work) {
		return assertTimeoutPreemptively(Duration.ofSeconds(60), () -> fence.run(jars, made::incrementAndGet, work, value -> 1));
	}

	private static Outcome<String> done(String value) {
		return new Outcome<>(value, null);
	}

	private static Outcome<String> refused(String problem) {
		return new Outcome<>(null, problem);
	}

	private static void busyUntilStopped() {
		while (true) Fence.check();
	}

	@Test
	void givesEachPartsResultInOrder() {
		List<String> jars = IntStream.range(0, 200).mapToObj(i -> "jar" + i).toList();
		List<Outcome<String>> outcomes = run(new Fence(Fence.Limits.DEFAULT), jars, (shared, part) -> "result" + part);
		assertEquals(IntStream.range(0, 200).mapToObj(i -> done("result" + i)).toList(), outcomes);
		assertEquals(1, made.get());
		assertEquals(List.of(), run(new Fence(SHORT), List.of(), (shared, part) -> ""));
	}

	@Test
	void stopsAJarThatTakesTooLongAndNoOther() throws InterruptedException {
		CountDownLatch ended = new CountDownLatch(1);
		List<Outcome<String>> outcomes = run(new Fence(SHORT), List.of("good", "bad", "fine"), (shared, part) -> {
			if (part != 1) return "ok";
			try {
				busyUntilStopped();
			} finally {
				ended.countDown();
			}
			return "never";
		});
		assertEquals(List.of(done("ok"), refused(Fence.TOO_LONG), done("ok")), outcomes);
		assertEquals(true, ended.await(10, TimeUnit.SECONDS));
	}

	/** What nobody thought of, too, only costs the jar that does it. */
	@Test
	void goesOnWithoutWorkThatNeverNotices() {
		AtomicInteger end = new AtomicInteger();
		try {
			List<String> jars = IntStream.range(0, 40).mapToObj(i -> i < 20 ? "bad" : "good" + i).toList();
			List<Outcome<String>> outcomes = run(new Fence(SHORT), jars, (shared, part) -> {
				while (part < 20 && end.get() == 0) Thread.onSpinWait();
				return "ok";
			});
			for (int i = 0; i < 40; i++) assertEquals(i < 20 ? refused(Fence.TOO_LONG) : done("ok"), outcomes.get(i));
		} finally {
			end.set(1);
		}
	}

	private static void work(long millis) {
		long end = System.nanoTime() + millis * 1_000_000;
		while (System.nanoTime() < end) Fence.check();
	}

	@Test
	void countsAllPartsOfAJarTogether() {
		List<String> jars = IntStream.range(0, 100).mapToObj(i -> "bundle").toList();
		List<Outcome<String>> outcomes = run(new Fence(SHORT), jars, (shared, part) -> {
			work(50);
			return "ok";
		});
		assertFalse(outcomes.stream().filter(done("ok")::equals).count() > 20, outcomes.toString());
		assertEquals(refused(Fence.TOO_LONG), outcomes.get(99));
	}

	@Test
	void aNewPassGivesTimeAgainButNotToAJarThatRanOut() {
		Fence fence = new Fence(SHORT);
		for (int pass = 0; pass < 4; pass++) {
			fence.restart();
			int now = pass;
			List<Outcome<String>> outcomes = run(fence, List.of("slow", "bad"), (shared, part) -> {
				if (part == 0) work(100);
				else if (now == 0) busyUntilStopped();
				return "ok";
			});
			assertEquals(List.of(done("ok"), refused(Fence.TOO_LONG)), outcomes);
		}
	}

	/** The error comes to whichever part asks for memory next, so that one says nothing about who took it. */
	@Test
	void findsTheJarThatFillsTheMemoryByItself() {
		CountDownLatch filled = new CountDownLatch(1);
		List<Outcome<String>> outcomes = run(new Fence(Fence.Limits.DEFAULT), List.of("victim", "bad", "fine", "bad"), (shared, part) -> {
			if (part == 1) {
				if (shared > 1) throw new OutOfMemoryError("made up");
				filled.countDown();
				busyUntilStopped();
			}
			if (part == 0 && shared == 1) {
				await(filled);
				throw new OutOfMemoryError("made up");
			}
			return "ok";
		});
		assertEquals(done("ok"), outcomes.get(0));
		assertEquals(refused(Fence.TOO_LARGE), outcomes.get(1));
		assertEquals(done("ok"), outcomes.get(2));
	}

	/** What finished parts gave stays until all are done, so together it may fill the memory although no part does. */
	@Test
	void limitsWhatTheResultsOfAJarTakeTogether() {
		Fence fence = new Fence(SHORT);
		List<String> jars = IntStream.range(0, 40).mapToObj(i -> i % 4 == 0 ? "good" + i : "bad").toList();
		for (int pass = 0; pass < 2; pass++) {
			List<Outcome<Integer>> outcomes = assertTimeoutPreemptively(Duration.ofSeconds(60),
					() -> fence.run(jars, () -> 1, (shared, part) -> part, part -> part % 4 == 0 ? 1000 : 34));
			for (int i = 0; i < 40; i++) assertEquals(i % 4 == 0 ? new Outcome<>(i, null) : new Outcome<>(null, Fence.TOO_LARGE), outcomes.get(i));
			fence.restart();
		}
	}

	@Test
	void aNewPassGivesRoomAgain() {
		Fence fence = new Fence(SHORT);
		for (int pass = 0; pass < 3; pass++) {
			fence.restart();
			assertEquals(List.of(new Outcome<>(0, null)), assertTimeoutPreemptively(Duration.ofSeconds(60),
					() -> fence.run(List.of("jar"), () -> 1, (shared, part) -> part, part -> 900)));
		}
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	/** With memory nearly full nothing fails, but hardly anything moves on. */
	@Test
	void aStandstillEndsLikeAFullMemory() {
		Fence fence = new Fence(new Fence.Limits(Duration.ofSeconds(30), Duration.ofMillis(300), 1000));
		List<Outcome<String>> outcomes = run(fence, List.of("bad", "fine"), (shared, part) -> {
			for (int i = 0; part == 0 && i < 100; i++) {
				Fence.check();
				sleep(100);
			}
			return "ok";
		});
		assertEquals(List.of(refused(Fence.TOO_LONG), done("ok")), outcomes);
		assertTrue(made.get() > 1, "what they share was made anew");
	}

	@Test
	void anUnexpectedExceptionIsTheProblemOfItsJar() {
		List<Outcome<String>> outcomes = run(new Fence(SHORT), List.of("bad", "deep", "odd", "fine"), (shared, part) -> {
			if (part == 0) throw new IllegalStateException("no");
			if (part == 1) throw new StackOverflowError();
			if (part == 2) throw new NoClassDefFoundError("gone");
			return "ok";
		});
		assertEquals(List.of(refused("it can't be checked: IllegalStateException"), refused("it can't be checked: StackOverflowError"),
				refused("it can't be checked: NoClassDefFoundError"), done("ok")), outcomes);
	}

	/** It still holds its memory while it ends, which the next one must not pay for. */
	@Test
	void aJarThatIsStoppedIsGoneBeforeTheNextIsTriedAlone() {
		AtomicBoolean gone = new AtomicBoolean();
		List<Outcome<String>> outcomes = run(new Fence(SHORT), List.of("full", "slow", "next"), (shared, part) -> {
			if (shared == 1) {
				if (part == 0) throw new OutOfMemoryError("made up");
				busyUntilStopped();
			}
			if (part == 1) {
				try {
					busyUntilStopped();
				} finally {
					sleep(400);
					gone.set(true);
				}
			}
			if (part == 2 && !gone.get()) throw new OutOfMemoryError("made up");
			return "ok";
		});
		assertEquals(List.of(done("ok"), refused(Fence.TOO_LONG), done("ok")), outcomes);
	}

	/** The game's files can't be read, or the cache can't be written: no jar's fault. */
	@Test
	void aFailureToReadOrWriteEndsAll() {
		Fence fence = new Fence(SHORT);
		assertEquals("disk", assertThrows(IOException.class, () -> fence.run(List.of("a", "b"), () -> 1, (shared, part) -> {
			throw new IOException("disk");
		}, value -> 1)).getMessage());
		assertEquals("disk", assertThrows(IOException.class, () -> fence.run(List.of("a"), () -> 1, (shared, part) -> {
			throw new UncheckedIOException(new IOException("disk"));
		}, value -> 1)).getMessage());
	}
	/** The launch is done again, and until then no mod is to be blamed for what the cache lost. */
	@Test
	void aCacheThatMayNotBeWrittenIsNoJarsFault(@TempDir Path game) throws IOException {
		TranslationCache first = new TranslationCache(game, true, true);
		first.trust("mods", true);
		first.endsWith("given");
		first.finish(5);
		first.worked().run();
		TranslationCache cache = new TranslationCache(game, true, true);
		assertTrue(cache.trust("mods", true));
		assertThrows(UnlikeLastLaunch.class, () -> new Fence(Fence.Limits.DEFAULT).run(List.of("a", "b"), () -> 1,
				(shared, part) -> cache.storeNested(new byte[] {1}), value -> 1));
	}

}
