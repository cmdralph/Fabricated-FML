package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class JarPoolTest {
	private static final int THREADS = 8;

	@TempDir
	Path folder;

	/** The checks of mod languages open their class paths from several threads at once. */
	@Test
	void severalThreadsGetTheSameArchiveOfEachJar() throws Exception {
		List<Path> jars = new ArrayList<>();
		for (int i = 0; i < 300; i++) jars.add(TestJars.create().text("is/" + i, "").write(folder.resolve(i + ".jar")));
		ExecutorService threads = Executors.newFixedThreadPool(THREADS);
		try (JarPool pool = new JarPool()) {
			CyclicBarrier start = new CyclicBarrier(THREADS);
			Callable<List<SafeArchive>> all = () -> {
				start.await();
				return jars.stream().map(pool::open).toList();
			};
			List<List<SafeArchive>> opened = new ArrayList<>();
			for (Future<List<SafeArchive>> one : threads.invokeAll(Collections.nCopies(THREADS, all))) opened.add(one.get());
			for (int jar = 0; jar < jars.size(); jar++) {
				assertNotNull(opened.get(0).get(jar), jars.get(jar).toString());
				for (List<SafeArchive> other : opened) assertSame(opened.get(0).get(jar), other.get(jar), jars.get(jar).toString());
			}
		} finally {
			threads.shutdown();
		}
	}
}
