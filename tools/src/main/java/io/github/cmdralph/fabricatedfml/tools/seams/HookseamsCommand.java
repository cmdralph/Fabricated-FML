package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.translate.FileTriggers;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.PatchedClasses;
import io.github.cmdralph.fabricatedfml.tools.Options;

/**
 * Writes {@code hooks.json}: which of the generated hooks load together, and what in a mod makes them load; and
 * {@code needs.json}: what each relies on, so that it isn't there without it.
 */
public final class HookseamsCommand {
	private HookseamsCommand() {
	}

	/**
	 * @param options {@code vanilla}, {@code patched} and {@code platform} jars; {@code listing}, the build's list of the
	 *                hooked methods; {@code out}, for {@code hooks.json}; {@code needs}, for {@code needs.json}; to measure instead of only build, {@code mods}, the jars measured,
	 *                {@code report}, the page written, and {@code config}, our platform.json, for what they can't use
	 */
	public static void run(Options options) throws IOException {
		if (options.has("mods") != options.has("report")) throw new IllegalArgumentException("--mods and --report go together");
		Listing listing = listing(options.path("listing"));
		Game game = game(options, Map.of());
		HookSeams.Result result = HookSeams.of(game, listing, files(options.paths("platform")), Set.of());
		String file = HooksFile.write(result.seams());
		write(options.path("out"), file);
		System.out.println("Hook seams: " + result.totals() + ", " + file.getBytes(StandardCharsets.UTF_8).length + " bytes");
		if (options.has("needs")) writeNeeds(options.path("needs"), result.needs());
		if (options.has("mods")) measure(game, result, options);
	}

	/** @param more classes to have among the platform's, by path */
	static Game game(Options options, Map<String, byte[]> more) throws IOException {
		Map<String, byte[]> platform = Jars.read(options.paths("platform"));
		platform.putAll(more);
		Map<String, byte[]> vanilla = Jars.read(options.paths("vanilla"));
		return new Game(vanilla, PatchedClasses.of(vanilla, Jars.read(List.of(options.path("patched"))), platform).files(), platform);
	}

	/** The triggers the files in the platform's jars hit. Its data maps repeat the values the game has without them. */
	static Set<String> files(List<Path> jars) throws IOException {
		Set<String> hit = new TreeSet<>();
		for (Path jar : jars) {
			if (!Files.isRegularFile(jar)) continue;
			try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
				DataFiles.search().collect(archive, hit);
			} catch (ArchiveException e) {
				throw new IOException(jar + " can't be read: " + e.getMessage(), e);
			}
		}
		hit.remove(FileTriggers.PREFIX + DataFiles.DATA_MAPS.trigger());
		return hit;
	}

	private static void writeNeeds(Path file, Map<String, List<List<String>>> needs) throws IOException {
		String text = Json.write(needs, false);
		write(file, text);
		System.out.println("Hook needs: " + needs.size() + " hooks, " + needs.values().stream().mapToInt(List::size).sum() + " groups, "
				+ text.getBytes(StandardCharsets.UTF_8).length + " bytes");
	}

	static Listing listing(Path file) throws IOException {
		try {
			return Listing.parse(Files.readString(file));
		} catch (JsonException e) {
			throw new IOException(file + " is broken: " + e.getMessage(), e);
		}
	}

	private static void measure(Game game, HookSeams.Result result, Options options) throws IOException {
		ModScan scan = new ModScan(options.has("config") ? unsupported(options.path("config")) : Map.of());
		List<ModFacts> mods = new ArrayList<>();
		for (Path jar : options.paths("mods")) mods.add(scan.scan(jar));
		Reach reach = new Reach(game, new Facts(game, new Names(game.platformClasses())), mods);
		StringBuilder page = new StringBuilder(new HookReport(result.seams(), reach).page(mods));
		mods.stream().filter(mod -> !mod.unsupported().isEmpty())
				.forEach(mod -> page.append("not translated: ").append(mod.name()).append(": ").append(String.join("; ", mod.unsupported())).append('\n'));
		scan.skippedJars.forEach(skipped -> page.append("not read: ").append(skipped.jar()).append(": ").append(skipped.reason()).append('\n'));
		page.append("\nhooks that can load without one that reads what they write:\n");
		result.unread().forEach(one -> page.append(one).append('\n'));
		page.append("\nmethods in which nothing tells what a mod would do, with what they use:\n");
		result.silent().forEach((method, uses) -> page.append(method.at()).append(' ').append(uses).append('\n'));
		page.append("\nseams (methods, triggers):\n");
		result.seams().forEach(seam -> page.append(seam.size()).append('\t').append(seam.triggers().size()).append('\t').append(seam.id())
				.append('\n'));
		write(options.path("report"), page.toString());
	}

	private static Map<String, String> unsupported(Path config) throws IOException {
		try {
			Map<String, String> unsupported = new TreeMap<>();
			if (Json.parseObject(Files.readString(config)).get("unsupported") instanceof Map<?, ?> map) {
				map.forEach((file, reason) -> unsupported.put(String.valueOf(file), String.valueOf(reason)));
			}
			return unsupported;
		} catch (JsonException e) {
			throw new IOException(config + " is broken: " + e.getMessage(), e);
		}
	}

	private static void write(Path file, String text) throws IOException {
		if (file.toAbsolutePath().getParent() != null) Files.createDirectories(file.toAbsolutePath().getParent());
		Files.writeString(file, text);
	}
}
