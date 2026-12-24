package io.github.cmdralph.fabricatedfml.core.resolve;

import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.mod;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.shuffled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;

/**
 * What NeoForge made of two real packs, and Forge of one and of a made-up folder. Each line of a record is a jar, with tabs between: where it is, its mods with what
 * they want to load after ({@code >}) or before ({@code <}), or its module's name, and for a bundled one what the list of
 * the jar around it says. A {@code ~} marks a jar in the mods folder that is no candidate here, or what it bundles.
 * A {@code -} marks a bundled mod that the platform supplies itself, so it is no candidate either. A mod's version follows
 * its id after a colon where that isn't 1.0, and {@code last} marks a jar that Forge lists last.
 */
class RecordedOrderTest {
	/** The jars that are loaded here, what else is in FML's lists, and the order it gave all of them. */
	private record Recorded(Dialect dialect, List<Candidate> candidates, List<JarTree> files, JarTree platform, List<String> order) {
	}

	@ParameterizedTest
	@CsvSource({"26.1.2, 81", "26.4.1, 78"})
	void modsLoadInTheOrderNeoForgeLoadsThemIn(String version, int mods) throws IOException {
		assertOrder(read("neoforge-order-" + version + ".txt", Dialect.NEOFORGE), "neoforge", version, mods);
	}

	@ParameterizedTest
	@CsvSource({"corpus, 58", "made-up, 51"})
	void modsLoadInTheOrderForgeLoadsThemIn(String record, int mods) throws IOException {
		assertOrder(read("forge-order-" + record + ".txt", Dialect.FORGE), "forge", "1.20.1", mods);
	}

	private void assertOrder(Recorded recorded, String platform, String minecraft, int mods) {
		assertEquals(mods, recorded.order().size());
		Map<String, String> fabric = new HashMap<>();
		for (JarTree file : recorded.files()) {
			if (file.game()) file.mods().forEach(one -> fabric.put(one.id(), one.version()));
		}
		List<JarTree> mixed = new ArrayList<>(recorded.files());
		Collections.shuffle(mixed, new Random(1));
		Environment environment = new Environment(true, Map.of("minecraft", minecraft, platform, "1.0"), fabric, Map.of("javafml", "1.0"))
				.withFiles(mixed, recorded.platform())
				.under(new PlatformRules(recorded.dialect(), Map.of()));
		Resolution result = Mods.resolve(shuffled(recorded.candidates(), 2), Map.of(), environment);
		assertEquals(List.of(), result.disabled());
		List<String> loaded = ids(result.loaded());
		assertEquals(recorded.order().stream().filter(loaded::contains).toList(), loaded);
		// The game, the platform and what Fabric loads have their places among these.
		Set<String> others = new HashSet<>(recorded.order());
		others.removeAll(loaded);
		assertTrue(others.containsAll(environment.provided().keySet()));
		for (String id : others) {
			List<String> before = recorded.order().subList(0, recorded.order().indexOf(id)).stream().filter(loaded::contains).toList();
			assertEquals(before, ids(Resolver.before(id, result.loaded(), environment, result.replaced().keySet())), id);
		}
		assertEquals(recorded.order().size(), loaded.size() + others.size());
	}

	private static List<String> ids(List<Candidate> jars) {
		return jars.stream().flatMap(jar -> jar.file().mods().stream()).map(ModFile.Mod::id).toList();
	}

	private Recorded read(String name, Dialect dialect) throws IOException {
		String platform = dialect == Dialect.FORGE ? "forge" : "neoforge";
		List<Candidate> candidates = new ArrayList<>();
		List<JarTree> files = new ArrayList<>();
		Map<String, JarTree> trees = new HashMap<>();
		try (InputStream in = getClass().getResourceAsStream(name)) {
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
				if (line.startsWith("order: ")) {
					return new Recorded(dialect, candidates, files, trees.get(platform), List.of(line.substring("order: ".length()).split(" ")));
				}
				String[] fields = line.split("\t");
				boolean other = fields[0].startsWith("~");
				boolean supplied = fields[0].startsWith("-");
				String source = other || supplied ? fields[0].substring(1) : fields[0];
				int around = source.lastIndexOf(" > ");
				String fileName = around < 0 ? source : source.substring(around + 3);
				String flag = fields.length > 2 && (fields[2].equals("game") || fields[2].equals("library") || fields[2].equals("last")) ? fields[2] : null;
				JarTree tree;
				if (fields[1].startsWith("module ")) {
					tree = JarTree.library(fileName, fields[1].substring("module ".length()), null, "game".equals(flag) || "last".equals(flag));
					if (dialect.tellsLibrariesByFileName()) tree = tree.toldApartByFileName();
				} else {
					ModFile.Mod[] mods = Arrays.stream(fields[1].split(", ")).map(RecordedOrderTest::described).toArray(ModFile.Mod[]::new);
					tree = JarTree.of(fileName, List.of(mods), !"library".equals(flag));
				}
				if ("last".equals(flag)) tree = tree.listedLast();
				trees.put(source, tree);
				if (around >= 0) {
					int at = flag == null ? 2 : 3;
					String[] library = fields[at].split(":", -1);
					String path = fields.length > at + 3 ? fields[at + 3] : "META-INF/jarjar/" + fileName;
					trees.get(source.substring(0, around))
							.bundle(new NestedJar(library[0], library[1], fields[at + 2], fields[at + 1], path, fields.length > at + 4), tree);
				} else if (other && !source.equals(platform)) {
					files.add(tree);
				}
				// What a jar that is no candidate bundles is one all the same, but in the platform's jar and a Fabric mod's.
				boolean candidate = around < 0 ? !other : !source.startsWith(platform + " > ");
				if (candidate && !supplied && !tree.mods().isEmpty() && tree.game()) {
					candidates.add(new Candidate(new ModFile("javafml", "[1,)", "MIT", tree.mods(), List.of(), List.of()), source, around >= 0,
							source.split(" > ")[0], null, tree));
				}
			}
		}
		throw new IllegalStateException(name + " records no order");
	}

	/** {@code id:version >other <third} */
	private static ModFile.Mod described(String text) {
		String[] parts = text.split(" ");
		String[] named = parts[0].split(":", 2);
		return mod(named[0], named.length > 1 ? named[1] : "1.0", Stream.of(parts).skip(1)
				.map(one -> one.startsWith(">") ? Mods.after(one.substring(1)) : Mods.before(one.substring(1))).toArray(Dependency[]::new));
	}
}
