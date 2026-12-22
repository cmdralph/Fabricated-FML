package io.github.cmdralph.fabricatedfml.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * Runs the work on each jar so that one made to use up time or memory only loses itself, whatever in it does so. Each jar
 * has an amount of processor time for all its parts. Memory belongs to all of them, so when it runs out the rest is done
 * again one by one, and the one that fills it alone is at fault.
 */
public final class Fence {
	public static final String TOO_LONG = "checking it takes too long";
	public static final String TOO_LARGE = "checking it takes more memory than the game has";

	/**
	 * @param work  processor time for one jar and all it bundles, in one pass over the mods; the slowest of 221 real ones
	 *              takes half a second
	 * @param stuck how long one part may take by the clock before those left are done one by one: with memory nearly full
	 *              nothing fails, but collecting garbage takes most of the time
	 */
	public record Limits(Duration work, Duration stuck) {
		public static final Limits DEFAULT = new Limits(Duration.ofSeconds(15), Duration.ofSeconds(60));
	}

	/** @param problem why there is no value; null when there is one */
	public record Outcome<T>(T value, String problem) {
	}

	/** @param <S> what the parts share, made anew for each that runs alone */
	public interface Work<S, T> {
		T of(S shared, int part) throws IOException;
	}

	private static final long CHECK_MILLIS = 20;
	/** How long the work that was stopped has to notice it and let go of its memory. */
	private static final long STOP_MILLIS = 10_000;

	private final Limits limits;
	private final Map<Object, String> refused = new HashMap<>();
	private final Map<Object, Long> spent = new HashMap<>();

	public Fence(Limits limits) {
		this.limits = limits;
	}

	/** Starts a pass over all mods: each jar has its whole time again, except those that ran out of it before. */
	public void restart() {
		spent.clear();
	}

	/** Ends the work of a jar that has been given up. Called wherever work goes on for long. */
	public static void check() {
		if (Thread.currentThread() instanceof Worker worker && worker.stopped) throw new Stopped();
	}

	/**
	 * Does all parts, several at once.
	 *
	 * @param jars for each part, the jar in the mods folder it belongs to
	 * @throws IOException the first a part throws
	 */
	public <S, T> List<Outcome<T>> run(List<?> jars, Supplier<S> shared, Work<S, T> work) throws IOException {
		if (jars.isEmpty()) return List.of();
		List<Outcome<T>> outcomes = new ArrayList<>();
		for (Object jar : jars) outcomes.add(refused.containsKey(jar) ? new Outcome<>(null, refused.get(jar)) : null);
		if (!new Round<>(jars, outcomes, open(outcomes), shared.get(), work).finish().isEmpty()) {
			for (int part : open(outcomes)) {
				if (outcomes.get(part) != null) continue;
				String trouble = new Round<>(jars, outcomes, List.of(part), shared.get(), work).finish();
				if (!trouble.isEmpty()) refuse(jars, outcomes, jars.get(part), trouble);
			}
		}
		return outcomes;
	}

	private static List<Integer> open(List<?> outcomes) {
		return IntStream.range(0, outcomes.size()).filter(part -> outcomes.get(part) == null).boxed().toList();
	}

	private <T> void refuse(List<?> jars, List<Outcome<T>> outcomes, Object jar, String reason) {
		refused.put(jar, reason);
		for (int part : open(outcomes)) {
			if (jars.get(part).equals(jar)) outcomes.set(part, new Outcome<>(null, reason));
		}
	}

	/** Some parts done at once. All its state is guarded by itself. */
	private final class Round<S, T> {
		private final List<?> jars;
		private final List<Outcome<T>> outcomes;
		private final List<Integer> waiting;
		private final S shared;
		private final Work<S, T> work;
		private final Clock clock = new Clock();
		private final List<Worker> workers = new ArrayList<>();
		private final List<Worker> stopped = new ArrayList<>();
		/** Why all of them end early, whichever jar is at fault; empty while there is no reason to. */
		private String trouble = "";
		private IOException failure;

		Round(List<?> jars, List<Outcome<T>> outcomes, List<Integer> parts, S shared, Work<S, T> work) {
			this.jars = jars;
			this.outcomes = outcomes;
			this.waiting = new ArrayList<>(parts);
			this.shared = shared;
			this.work = work;
		}

		/** @return why it ended before all was done; empty when it is */
		String finish() throws IOException {
			boolean interrupted = false;
			synchronized (this) {
				int threads = Math.min(waiting.size(), Runtime.getRuntime().availableProcessors());
				for (int i = 0; i < threads; i++) hire();
				while (failure == null && trouble.isEmpty() && !workers.isEmpty()) {
					try {
						wait(CHECK_MILLIS);
					} catch (InterruptedException e) {
						interrupted = true;
					}
					watch();
				}
				for (Worker worker : List.copyOf(workers)) dismiss(worker);
			}
			if (!trouble.isEmpty()) {
				long end = System.nanoTime() + STOP_MILLIS * 1_000_000;
				for (Worker worker : stopped) {
					try {
						worker.join(Math.max(1, (end - System.nanoTime()) / 1_000_000));
					} catch (InterruptedException e) {
						interrupted = true;
					}
				}
			}
			if (interrupted) Thread.currentThread().interrupt();
			if (failure != null) throw failure;
			return trouble;
		}

		private void hire() {
			Worker worker = new Worker(this);
			workers.add(worker);
			worker.start();
		}

		private void dismiss(Worker worker) {
			worker.stopped = true;
			workers.remove(worker);
			stopped.add(worker);
		}

		private void watch() {
			Map<Object, Long> now = new HashMap<>(spent);
			for (Worker worker : workers) {
				if (worker.part < 0) continue;
				now.merge(jars.get(worker.part), clock.of(worker) - worker.began, Long::sum);
				if (System.nanoTime() - worker.beganAt > limits.stuck().toNanos()) trouble = TOO_LONG;
			}
			now.forEach((jar, time) -> {
				if (time <= limits.work().toNanos() || refused.containsKey(jar)) return;
				refuse(jars, outcomes, jar, TOO_LONG);
				for (Worker worker : List.copyOf(workers)) {
					if (worker.part < 0 || !jars.get(worker.part).equals(jar)) continue;
					dismiss(worker);
					hire();
				}
			});
		}

		/** The next part, or -1 when there is none. */
		private synchronized int next(Worker worker) {
			while (!worker.stopped && !waiting.isEmpty()) {
				int part = waiting.remove(0);
				if (outcomes.get(part) != null) continue;
				worker.began = clock.of(worker);
				worker.beganAt = System.nanoTime();
				return worker.part = part;
			}
			workers.remove(worker);
			notifyAll();
			return -1;
		}

		private synchronized void done(Worker worker, Outcome<T> outcome) {
			if (worker.stopped) return;
			spent.merge(jars.get(worker.part), clock.of(worker) - worker.began, Long::sum);
			outcomes.set(worker.part, outcome);
			worker.part = -1;
		}

		private synchronized void failed(Worker worker, IOException e) {
			if (!worker.stopped && failure == null) failure = e;
			notifyAll();
		}

		private synchronized void ranOut(Worker worker) {
			if (!worker.stopped) trouble = TOO_LARGE;
			notifyAll();
		}

		void work(Worker worker) {
			for (int part = next(worker); part >= 0; part = next(worker)) {
				try {
					done(worker, new Outcome<>(work.of(shared, part), null));
				} catch (Stopped e) {
					return;
				} catch (OutOfMemoryError e) {
					ranOut(worker);
					return;
				} catch (IOException e) {
					failed(worker, e);
					return;
				} catch (UncheckedIOException e) {
					failed(worker, e.getCause());
					return;
				} catch (RuntimeException | StackOverflowError e) {
					done(worker, new Outcome<>(null, "it can't be checked: " + e.getClass().getSimpleName()));
				}
			}
		}
	}

	private static final class Worker extends Thread {
		private final Round<?, ?> round;
		private volatile boolean stopped;
		private int part = -1;
		private long began;
		private long beganAt;

		Worker(Round<?, ?> round) {
			super("Fabricated-FML check");
			this.round = round;
			setDaemon(true);
		}

		@Override
		public void run() {
			round.work(this);
		}
	}

	/** Processor time, which another busy program doesn't add to; the time of day where the JVM can't tell. */
	private static final class Clock {
		private final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
		private final boolean known = threads.isThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled();

		long of(Thread thread) {
			return known ? Math.max(0, threads.getThreadCpuTime(thread.getId())) : System.nanoTime();
		}
	}

	/** No exception, so that nothing takes it for a problem of what it was looking at. */
	private static final class Stopped extends Error {
		private static final long serialVersionUID = 1L;

		Stopped() {
			super(null, null, false, false);
		}
	}
}
