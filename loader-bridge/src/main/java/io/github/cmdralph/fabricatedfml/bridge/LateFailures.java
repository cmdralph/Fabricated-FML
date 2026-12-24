package io.github.cmdralph.fabricatedfml.bridge;

import java.io.IOException;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.cmdralph.fabricatedfml.core.report.Report;

/** Mods that were to load and turned out unable to, as the game started: the report and the world guard say so. */
public final class LateFailures {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated-FML");
	private static Report report;
	private static Path gameDir;

	private LateFailures() {
	}

	/** Writes this launch's report under {@code folder}, and again for each mod that fails from here on. */
	static synchronized void watch(Report launch, Path folder) {
		report = launch;
		gameDir = folder;
		write();
	}

	public static synchronized void add(String id, String reason) {
		WorldGuard.failed(id, reason);
		GameWorked.failed();
		if (report == null) return;
		report.failed(id, reason);
		write();
	}

	/** The report only informs, so the game goes on without it. */
	private static void write() {
		try {
			report.write(gameDir);
		} catch (IOException e) {
			LOGGER.warn("The report can't be written", e);
		}
	}
}
