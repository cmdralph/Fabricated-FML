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

	/** @param written the report of this launch, under {@code folder} */
	static synchronized void watch(Report written, Path folder) {
		report = written;
		gameDir = folder;
	}

	public static synchronized void add(String id, String reason) {
		WorldGuard.failed(id, reason);
		if (report == null) return;
		try {
			report.failed(id, reason).write(gameDir);
		} catch (IOException e) {
			LOGGER.warn("The report can't be written", e);
		}
	}
}
