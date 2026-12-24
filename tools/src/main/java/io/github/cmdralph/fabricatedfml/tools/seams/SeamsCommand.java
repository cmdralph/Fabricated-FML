package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Options;

/**
 * Lists every place where the platform's patched game calls into the platform, sorts them into seams and ranks those by
 * how many mods reach them.
 */
public final class SeamsCommand {
	private SeamsCommand() {
	}

	/**
	 * @param options {@code vanilla}, {@code patched} and {@code platform} jars; {@code ours}, our runtime library;
	 *                {@code mods}, those ranked, and {@code dependencies}, those they build on; {@code config}, our
	 *                platform.json; {@code listing}, the methods the build generates hooks for; {@code out} and {@code markdown};
	 *                {@code kind}, {@code forge} for Forge's, which then needs {@code names}, the table of names
	 */
	public static void run(Options options) throws IOException {
		Game game = Game.read(options, Map.of());
		Path config = options.has("config") ? options.path("config") : game.vocabulary.config();
		Map<?, ?> platform;
		try {
			platform = Json.parseObject(Files.readString(config));
		} catch (JsonException e) {
			throw new IOException(config + " is broken: " + e.getMessage(), e);
		}
		SeamsReport report = analyse(game, options.has("ours") ? Jars.read(List.of(options.path("ours"))) : Map.of(),
				options.has("listing") ? HookseamsCommand.listing(options.path("listing")) : new Listing(List.of()),
				options.has("mods") ? options.paths("mods") : List.of(),
				options.has("dependencies") ? options.paths("dependencies") : List.of(), platform);
		write(options.path("out"), Json.write(report.json(), true));
		if (options.has("markdown")) write(options.path("markdown"), report.markdown());
		System.out.println("Seams: " + report.json().get("totals"));
	}

	static SeamsReport analyse(Game game, Map<String, byte[]> ours, Listing listing, List<Path> mods, List<Path> dependencies, Map<?, ?> platform)
			throws IOException {
		Names names = new Names(game.vocabulary, game.platformClasses());
		Facts facts = new Facts(game, names);
		List<List<HookPoint>> methods = HookPoints.find(game, new Walk(game, facts));
		OurMixins mixins = OurMixins.read(game, ours, listing);

		ModScan scan = new ModScan(game, strings(platform.get("unsupported")));
		List<ModFacts> ranked = new ArrayList<>();
		for (Path jar : mods) ranked.add(scan.scan(jar));
		List<ModFacts> all = new ArrayList<>(ranked);
		// Only their classes' hierarchy counts, so what they can't translate isn't reported; what couldn't be read of them is.
		ModScan libraries = new ModScan(game, Map.of());
		for (Path jar : dependencies) all.add(libraries.scan(jar));
		scan.skippedJars.addAll(libraries.skippedJars);
		Reach reach = new Reach(game, facts, all);

		List<String> client = list(platform.get("clientPackages"));
		List<SeamsReport.Entry> entries = new ArrayList<>();
		new Grouping(game.vocabulary, facts, names).group(methods).forEach((id, group) -> {
			List<HookPoint> points = List.copyOf(group.points());
			boolean onlyClient = !points.isEmpty() && points.stream()
					.allMatch(point -> game.vocabulary.isClientClass(point.owner()) || client.stream().anyMatch(point.owner()::startsWith));
			List<SeamsReport.Reached> reached = new ArrayList<>();
			for (ModFacts mod : ranked.stream().sorted(Comparator.comparing(ModFacts::name)).toList()) {
				List<String> via = group.triggers().stream().filter(trigger -> reach.hits(mod, trigger)).map(Trigger::name).distinct().toList();
				if (!via.isEmpty()) reached.add(new SeamsReport.Reached(mod.name(), via));
			}
			// A row for data files alone says nothing when no mod has any.
			if (points.isEmpty() && reached.isEmpty()) return;
			entries.add(new SeamsReport.Entry(id, List.copyOf(group.triggers()), points, points.stream().map(mixins::status).toList(), reached,
					onlyClient));
		});
		return new SeamsReport(game.vocabulary.product(), entries, methods.size(), ranked, scan);
	}

	private static Map<String, String> strings(Object value) {
		Map<String, String> strings = new TreeMap<>();
		if (value instanceof Map<?, ?> map) map.forEach((key, one) -> strings.put(String.valueOf(key), String.valueOf(one)));
		return strings;
	}

	private static List<String> list(Object value) {
		return value instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
	}

	private static void write(Path file, String text) throws IOException {
		if (file.toAbsolutePath().getParent() != null) Files.createDirectories(file.toAbsolutePath().getParent());
		Files.writeString(file, text);
	}
}
