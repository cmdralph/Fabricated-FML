package io.github.cmdralph.fabricatedfml.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import java.util.stream.IntStream;

import io.github.cmdralph.fabricatedfml.core.cache.CacheException;
import io.github.cmdralph.fabricatedfml.core.cache.UnlikeLastLaunch;

/**
 * Runs the work on each jar so that one made to use up time or memory only loses itself, whatever in it does so. Each jar
 * has an amount of processor time for all its parts. Memory belongs to all of them, so when it runs out the rest is done
 * again one by one, and the one that fills it alone is at fault. What the parts give stays there until all are done, so
 * each jar may only have so much of it.
 */
public final class Fence {
	public static final String TOO_LONG = "checking it takes too long";
	public static final String TOO_LARGE = "checking it takes too much memory";

	/**
	 * @param work  processor time for one jar and all it bundles, in one pass over the mods; at a first launch the slowest
	 *              of 221 real ones takes about one second, and three where other programs keep the computer busy
	 * @param stuck how long one part may take by the clock before those left are done one by one: with memory nearly full
	 *              nothing fails, but collecting garbage takes most of the time
	 * @param kept  bytes of what the parts of one jar give, in one pass over the mods; the members of its classes are most of it,
	 *              which reach 13 million
	 */
	public record Limits(Duration work, Duration stuck, long kept) {
		public static final Limits DEFAULT = new Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 64 << 20);
	}

	/** @param problem why there is no value; null when there is one */
	public record Outcome<T>(T value, String problem) {
	}

	/** @param <S> what the parts share, made anew for each that runs alone */
	public interface Work<S, T> {
		T of(S shared, int part) throws IOException;
	}

	/** How often in all: a jar could be slow beside every other one that is tried. */
	private static final int MAX_FORGIVEN = 3;
	private static final long CHECK_MILLIS = 20;
	/** How long the work that was stopped has to notice it and let go of its memory. */
	private static final long STOP_MILLIS = 10_000;

	private final Limits limits;
	private final Map<Object, String> refused = new HashMap<>();
	private final Set<Object> forgiven = new HashSet<>();
	private final Map<Object, Integer> timesForgiven = new HashMap<>();
	private final Map<Object, Long> spent = new HashMap<>();
	private final Map<Object, Long> kept = new HashMap<>();

	public Fence(Limits limits) {
		this.limits = limits;
	}

	/** Starts a pass over all mods: each jar has its whole time and room again, except those that ran out of one before. */
	public void restart() {
		spent.clear();
		kept.clear();
	}

	/** Lets a jar that ran out try once more: what was there beside it then may be what took so much. */
	public void forgive(Object jar) {
		if (!refused.containsKey(jar) || !forgiven.add(jar)) return;
		refused.remove(jar);
		timesForgiven.merge(jar, 1, Integer::sum);
	}

	/** Those that did well once they were forgiven may run out again beside others, and be forgiven again. */
	public void forget() {
		forgiven.removeIf(jar -> !refused.containsKey(jar) && timesForgiven.get(jar) < MAX_FORGIVEN);
	}

	/** Why a jar gets no result, whatever its other parts gave; null when it may have one. */
	public String refusal(Object jar) {
		return refused.get(jar);
	}

	/** Whether a jar ran out once more after it was forgiven, so that nothing beside it can be told any more. */
	public boolean isRefusedForGood(Object jar) {
		return refused.containsKey(jar) && forgiven.contains(jar);
	}

	/** Ends the work of a jar that has been given up. Called wherever work goes on for long. */
	public static void check() {
		if (Thread.currentThread() instanceof Worker worker && worker.stopped) throw new Stopped();
	}

	/**
	 * Does all parts, several at once.
	 *
	 * @param jars for each part, the jar in the mods folder it belongs to
	 * @param size about how many bytes what a part gives takes
	 * @throws IOException    the first a part throws
	 * @throws CacheException the same: no jar is to blame for either
	 */
	public <S, T> List<Outcome<T>> run(List<?> jars, Supplier<S> shared, Work<S, T> work, ToLongFunction<T> size) throws IOException {
		if (jars.isEmpty()) return List.of();
		List<Outcome<T>> outcomes = new ArrayList<>();
		for (Object jar : jars) outcomes.add(refused.containsKey(jar) ? new Outcome<>(null, refused.get(jar)) : null);
		if (!new Round<>(jars, outcomes, open(outcomes), shared.get(), work, size).finish().isEmpty()) {
			for (int part : open(outcomes)) {
				if (outcomes.get(part) != null) continue;
				String known = refused.get(jars.get(part));
				String trouble = known != null ? known : new Round<>(jars, outcomes, List.of(part), shared.get(), work, size).finish();
				if (!trouble.isEmpty()) refuse(jars, outcomes, jars.get(part), trouble);
			}
		}
		return outcomes;
	}

	private static List<Integer> open(List<?> outcomes) {
		return IntStream.range(0, outcomes.size()).filter(part -> outcomes.get(part) == null).boxed().toList();
	}

	/** Also lets go of what its other parts gave. */
	private <T> void refuse(List<?> jars, List<Outcome<T>> outcomes, Object jar, String reason) {
		refused.put(jar, reason);
		Outcome<T> outcome = new Outcome<>(null, reason);
		for (int part = 0; part < outcomes.size(); part++) {
			if (jars.get(part).equals(jar)) outcomes.set(part, outcome);
		}
	}

	/** Some parts done at once. All its state is guarded by itself. */
	private final class Round<S, T> {
		private final List<?> jars;
		private final List<Outcome<T>> outcomes;
		private final List<Integer> waiting;
		private final S shared;
		private final Work<S, T> work;
		private final ToLongFunction<T> size;
		private final Clock clock = new Clock();
		/** All there have been, and those of them that still work. */
		private final List<Worker> hired = new ArrayList<>();
		private final List<Worker> workers = new ArrayList<>();
		/** Why all of them end early, whichever jar is at fault; empty while there is no reason to. */
		private String trouble = "";
		private Exception failure;

		Round(List<?> jars, List<Outcome<T>> outcomes, List<Integer> parts, S shared, Work<S, T> work, ToLongFunction<T> size) {
			this.jars = jars;
			this.outcomes = outcomes;
			this.waiting = new ArrayList<>(parts);
			this.shared = shared;
			this.work = work;
			this.size = size;
		}

		/** @return why it ended before all was done; empty when it is */
		String finish() throws IOException {
			boolean interrupted = false;
			synchronized (this) {
				try {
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
				} catch (OutOfMemoryError e) {
					trouble = TOO_LARGE;
				}
				// By number, as there may be no memory left to ask for.
				for (int i = 0; i < hired.size(); i++) hired.get(i).stopped = true;
			}
			// One that was stopped may still hold much memory, which what comes next would be blamed for.
			long end = System.nanoTime() + STOP_MILLIS * 1_000_000;
			for (int i = 0; i < hired.size() && failure == null; i++) {
				try {
					hired.get(i).join(Math.max(1, (end - System.nanoTime()) / 1_000_000));
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
			if (interrupted) Thread.currentThread().interrupt();
			if (failure instanceof IOException e) throw e;
			if (failure instanceof RuntimeException e) throw e;
			return trouble;
		}

		private void hire() {
			Worker worker = new Worker(this);
			hired.add(worker);
			workers.add(worker);
			worker.start();
		}

		private void dismiss(Worker worker) {
			worker.stopped = true;
			workers.remove(worker);
		}

		private void watch() {
			Map<Object, Long> now = new HashMap<>(spent);
			for (Worker worker : workers) {
				if (worker.part < 0) continue;
				now.merge(jars.get(worker.part), clock.of(worker) - worker.began, Long::sum);
				if (System.nanoTime() - worker.beganAt > limits.stuck().toNanos()) trouble = TOO_LONG;
			}
			now.forEach((jar, time) -> {
				if (time > limits.work().toNanos() && !refused.containsKey(jar)) giveUp(jar, TOO_LONG);
			});
		}

		private void giveUp(Object jar, String reason) {
			refuse(jars, outcomes, jar, reason);
			for (Worker worker : List.copyOf(workers)) {
				if (worker.part < 0 || !jars.get(worker.part).equals(jar)) continue;
				dismiss(worker);
				hire();
			}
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

		private synchronized void done(Worker worker, Outcome<T> outcome, long bytes) {
			if (worker.stopped) return;
			Object jar = jars.get(worker.part);
			spent.merge(jar, clock.of(worker) - worker.began, Long::sum);
			outcomes.set(worker.part, outcome);
			worker.part = -1;
			if (kept.merge(jar, bytes, Long::sum) > limits.kept()) giveUp(jar, TOO_LARGE);
		}

		private synchronized void failed(Worker worker, Exception e) {
			if (!worker.stopped && failure == null) failure = e;
			notifyAll();
		}

		private synchronized void ranOut(Worker worker) {
			if (!worker.stopped) trouble = TOO_LARGE;
			notifyAll();
		}

		/** However it ends, whoever waits for it is told: memory may run out anywhere in it. */
		void work(Worker worker) {
			try {
				for (int part = next(worker); part >= 0; part = next(worker)) {
					try {
						T value = work.of(shared, part);
						done(worker, new Outcome<>(value, null), size.applyAsLong(value));
					} catch (Stopped | OutOfMemoryError | CacheException | UnlikeLastLaunch e) {
						throw e;
					} catch (UncheckedIOException e) {
						throw e.getCause();
					} catch (RuntimeException | Error e) {
						done(worker, new Outcome<>(null, "it can't be checked: " + e.getClass().getSimpleName()), 0);
					}
				}
			} catch (Stopped e) {
				// Its jar was given up, and another took its place.
			} catch (IOException | CacheException | UnlikeLastLaunch e) {
				failed(worker, e);
			} catch (OutOfMemoryError e) {
				ranOut(worker);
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
