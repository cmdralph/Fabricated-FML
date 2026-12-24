package io.github.cmdralph.fabricatedfml.probe;

import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What the probe writes: sorted maps and lists of text, the same on every run of one side, so that two sides can be
 * compared. Times, random ids and addresses are taken out of what errors say, and the names of the game's classes and
 * members, which are Mojang's and SRG's on Forge and Intermediary's on Fabric.
 */
final class Findings {
	static final Logger LOGGER = LoggerFactory.getLogger(FfmlProbe.ID);

	private static final int MAX_MESSAGE = 300;
	/** Each is replaced by the text after it: what differs from run to run, or from loader to loader. */
	private static final String[][] NOISE = {
			{"\\s+", " "},
			{"(cannot be cast to (?:class )?\\S+).*", "$1"},
			{"\\$\\$Lambda[^\\s;,)]*", "\\$\\$Lambda"},
			{"\\b[a-z]+\\$[a-z]{3}\\d{3}\\$", "mixin\\$"},
			{"(?:net[./]minecraft|com[./]mojang[./]blaze3d)[./][\\w$./]*", "<game class>"},
			{"\\b(?:[mf]_\\d+_|(?:method|field|comp)_\\d+)", "<member>"},
			{"@[0-9a-f]{4,}", "@?"},
			{"\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b", "<uuid>"},
			{"(\\['[^']*'/)\\d+", "$1?"},
	};
	private static final List<Pattern> PATTERNS = patterns();

	private final Map<String, Object> root = new TreeMap<>();
	private final String gameDir;

	/** Something a mod may break. */
	interface Step {
		void run() throws Exception;
	}

	Findings(String side, Path gameDir) {
		this.gameDir = gameDir.toAbsolutePath().normalize().toString();
		root.put("side", side);
	}

	/** Whether a namespace is a mod's: not the game's, the platform's, Fabric API's or the probe's own. */
	static boolean wanted(String namespace) {
		return !(namespace.equals("minecraft") || namespace.equals("forge") || namespace.equals("c")
				|| namespace.startsWith("fabric") || namespace.equals(FfmlProbe.ID));
	}

	static boolean wanted(ResourceLocation id) {
		return wanted(id.getNamespace());
	}

	/** A part of the findings, a map by name. */
	@SuppressWarnings("unchecked")
	Map<String, Object> section(String name) {
		return (Map<String, Object>) root.computeIfAbsent(name, key -> new TreeMap<String, Object>());
	}

	/** Kept only when there is something in it. */
	void put(String section, String key, Map<?, ?> value) {
		if (!value.isEmpty()) {
			section(section).put(key, value);
		}
	}

	void list(String name, List<String> values) {
		if (!values.isEmpty()) {
			root.put(name, values.stream().sorted().toList());
		}
	}

	/** Runs a step; what it throws is written down and the next one goes on. Returns that, or null. */
	String attempt(Step step) {
		try {
			step.run();
			return null;
		} catch (Throwable e) {
			return describe(e);
		}
	}

	/** Runs a step for one thing of a mod; what it throws stands in the thing's record under the step's name. */
	void attempt(Map<String, Object> record, String field, Step step) {
		String error = attempt(step);
		if (error != null) {
			record.putIfAbsent(field, error);
		}
	}

	/** A step that belongs to no thing of a mod: its failure goes under "errors". */
	void guard(String what, Step step) {
		String error = attempt(step);
		if (error != null) {
			LOGGER.error("PROBE {} failed: {}", what, error);
			section("errors").put(what, error);
		}
	}

	/** The class and message of what was thrown, and of what caused it. */
	String describe(Throwable thrown) {
		// Running out of memory is not the fault of the step that happened to ask for some.
		if (thrown instanceof VirtualMachineError error && !(thrown instanceof StackOverflowError)) {
			throw error;
		}
		Throwable cause = thrown;
		for (int i = 0; i < 16 && cause.getCause() != null && cause.getCause() != cause; i++) {
			cause = cause.getCause();
		}
		String text = "error: " + one(thrown);
		return cause == thrown ? text : text + ", caused by " + one(cause);
	}

	private String one(Throwable thrown) {
		String message;
		try {
			message = thrown.getMessage();
		} catch (RuntimeException e) {
			message = "(its message can't be read)";
		}
		return plain(thrown.getClass().getName()) + (message == null ? "" : ": " + clean(message));
	}

	/** A text without what differs between two runs or two sides, and not too long. */
	String clean(String text) {
		String cleaned = plain(text);
		return cleaned.length() <= MAX_MESSAGE ? cleaned : cleaned.substring(0, MAX_MESSAGE) + "...";
	}

	/** A text without what differs between two runs or two sides, at its full length. */
	String plain(String text) {
		String cleaned = text.replace(gameDir, "<game>");
		for (int i = 0; i < NOISE.length; i++) {
			cleaned = PATTERNS.get(i).matcher(cleaned).replaceAll(NOISE[i][1]);
		}
		return cleaned;
	}

	private static List<Pattern> patterns() {
		List<Pattern> patterns = new ArrayList<>();
		for (String[] noise : NOISE) {
			patterns.add(Pattern.compile(noise[0]));
		}
		return patterns;
	}

	/** Writes probe.json, whole or not at all, and the line the runner waits for. */
	void write() {
		Path target = Path.of(gameDir, "probe.json");
		try {
			Path part = Path.of(gameDir, "probe.json.new");
			Files.writeString(part, new GsonBuilder().disableHtmlEscaping().create().toJson(root) + '\n');
			Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("PROBE can't write {}", target, e);
		}
		LOGGER.info("PROBE done");
	}
}
