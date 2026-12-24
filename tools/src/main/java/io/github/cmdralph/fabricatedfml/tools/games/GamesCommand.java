package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.forge.Side;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Options;
import io.github.cmdralph.fabricatedfml.tools.SrgNames;

/**
 * Makes the games of Forge 1.20.1 that the generators compare, both with the names that Fabric runs the game in. It is run
 * twice, with the table of names made between, which {@code names --renamed} proves against the plain games:
 *
 * <ul>
 * <li>{@code --loader --intermediary --client --server --out} writes {@code client.jar} and {@code server.jar}, the plain
 * games exactly as Fabric Loader renames them.
 * <li>{@code --names --srg --patched --forge --patches --libraries --out}, with those two in {@code --out}, writes
 * {@code patched.jar}, the game as Forge patches it, its coremods change it and {@link PreparedGame} makes it, which the
 * generators read as it is; {@code forge/<side>/}, Forge's jars; {@code lambdas.json}, which pairs the lambdas of the two
 * games; and {@code report.json}, which classes differ. It fails when a class doesn't verify, an SRG name is left, or a
 * class differs that neither a patch nor a coremod names.
 * </ul>
 *
 * <p>Nothing of what it writes may be shipped or committed: it is Mojang's game and Forge's.
 */
public final class GamesCommand {
	private GamesCommand() {
	}

	public static void run(Options options) throws IOException {
		Path out = options.path("out").toAbsolutePath();
		Files.createDirectories(out);
		if (options.has("names")) forge(options, out);
		else plain(options, out);
	}

	private static void plain(Options options, Path out) throws IOException {
		try (LoaderRemap remap = new LoaderRemap(options.paths("loader"))) {
			remap.remap(options.path("intermediary"), options.path("client"), out.resolve("client.jar"));
			remap.remap(options.path("intermediary"), options.path("server"), out.resolve("server.jar"));
		}
		System.out.println("Plain games: " + out.resolve("client.jar") + ", " + out.resolve("server.jar"));
	}

	private static void forge(Options options, Path out) throws IOException {
		String table = Files.readString(options.path("names"), StandardCharsets.UTF_8);
		Names names = Names.parse(table);
		List<Path> jars = options.paths("forge");
		// The patched jar holds only what Forge changes, and is laid over the plain SRG jar.
		Map<String, byte[]> game = classes(List.of(options.path("patched"), options.path("srg")));
		Map<String, Integer> coremods = Coremods.apply(Jars.read(List.of(jars.get(0))), game);

		Hierarchy forge = new Hierarchy();
		for (Path jar : jars) forge.add(Jars.read(List.of(jar)));
		Jarred.renameComponents(game, names, forge);
		Path renamed = out.resolve("renamed.jar");
		Jarred.rename(game, renamed, names, forge);
		Map<String, byte[]> patched = Jars.read(List.of(renamed));
		Files.delete(renamed);

		Set<String> ofPatches = patchTargets(options.path("patches"));
		Set<String> targets = Stream.concat(ofPatches.stream(), coremods.keySet().stream()).collect(Collectors.toSet());
		Set<String> named = game.keySet().stream().map(entry -> entry.substring(0, entry.length() - ".class".length()))
				// A patch file is for a class with all that is nested in it, a coremod for the class it names.
				.filter(name -> targets.contains(name) || name.indexOf('$') > 0 && ofPatches.contains(name.substring(0, name.indexOf('$'))))
				.map(names::type).collect(Collectors.toCollection(TreeSet::new));
		Map<String, byte[]> client = classes(List.of(out.resolve("client.jar")));
		GameCheck.Differences differences = GameCheck.compare(client, patched, named);
		Map<String, Object> lambdas = lambdas(client, patched, differences.changed());
		write(out.resolve("lambdas.json"), lambdas);
		patched = PreparedGame.prepare(client, patched, SrgNames.parse(table), Json.write(lambdas, false));
		PreparedGame.writeFactories(patched, new Hierarchy().add(patched).add(classes(jars)));
		DeterministicJarWriter.write(out.resolve("patched.jar"), patched);
		Map<Side, Map<String, byte[]>> platform = ForgeJars.write(jars, names, new Hierarchy().add(game).add(classes(jars)), patched,
				out.resolve("forge"));

		int texts = 0;
		// Forge's jars that are used as published are among what the game runs with.
		ClassBytesSource libraries = Jars.classes(classes(Stream.concat(options.paths("libraries").stream(), jars.stream()).toList()));
		GameCheck.verify(client, libraries);
		GameCheck.verify(classes(List.of(out.resolve("server.jar"))), libraries);
		for (Map<String, byte[]> ofSide : platform.values()) {
			Map<String, byte[]> whole = new TreeMap<>(patched);
			whole.putAll(ofSide);
			texts = GameCheck.noSrgNames(whole, names);
			GameCheck.verify(whole, libraries);
		}

		Map<String, Object> report = new LinkedHashMap<>();
		report.put("classes", (long) patched.size());
		report.put("patchFiles", (long) ofPatches.size());
		report.put("coremods", coremods.entrySet().stream()
				.collect(Collectors.toMap(e -> names.type(e.getKey()), e -> (long) e.getValue(), (one, other) -> one, TreeMap::new)));
		report.put("changed", differences.changed());
		List<String> added = patched.keySet().stream().filter(entry -> entry.endsWith(".class") && !client.containsKey(entry))
				.map(entry -> entry.substring(0, entry.length() - ".class".length())).sorted().toList();
		report.put("added", added);
		report.put("onlyAttributes", differences.restated());
		report.put("namedButSame", differences.untouched());
		report.put("stringsWithSrgNames", (long) texts);
		write(out.resolve("report.json"), report);
		System.out.printf("Forge's game: %d classes, %d changed and %d new, %d differ only in attributes, %d named by a patch or coremod "
				+ "are the same; every class verifies; lambdas of %d classes paired%n", patched.size(), differences.changed().size(),
				added.size(), differences.restated().size(), differences.untouched().size(), lambdas.size());
	}

	/** The classes of the jars; the first jar that has one wins. */
	private static Map<String, byte[]> classes(List<Path> jars) throws IOException {
		Map<String, byte[]> files = Jars.read(jars);
		files.keySet().removeIf(entry -> !entry.endsWith(".class") || entry.startsWith("META-INF/"));
		return files;
	}

	/** The classes that the patch files are for, by the names they have there, which are Mojang's. */
	private static Set<String> patchTargets(Path folder) throws IOException {
		try (Stream<Path> files = Files.walk(folder)) {
			Set<String> targets = files.filter(file -> file.toString().endsWith(".java.patch"))
					.map(file -> folder.relativize(file).toString().replace('\\', '/').replace(".java.patch", ""))
					.collect(Collectors.toCollection(TreeSet::new));
			if (targets.isEmpty()) throw new GameException("No patch files in " + folder);
			return targets;
		}
	}

	/** By class, the lambdas of the patched game that the plain one has under another name, or none. */
	private static Map<String, Object> lambdas(Map<String, byte[]> plain, Map<String, byte[]> patched, List<String> changed) {
		Map<String, Object> pairs = new TreeMap<>();
		for (String name : changed) {
			Lambdas.Pairs found = Lambdas.pair(tree(plain.get(name + ".class")), tree(patched.get(name + ".class")));
			if (found.isEmpty()) continue;
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("paired", found.paired());
			entry.put("plainOnly", found.plainOnly());
			entry.put("patchedOnly", found.patchedOnly());
			pairs.put(name, entry);
		}
		return pairs;
	}

	private static ClassNode tree(byte[] data) {
		ClassNode type = new ClassNode();
		new ClassReader(data).accept(type, ClassReader.SKIP_FRAMES);
		return type;
	}

	private static void write(Path file, Map<String, Object> json) throws IOException {
		Files.writeString(file, Json.write(json, true) + "\n", StandardCharsets.UTF_8);
	}
}
