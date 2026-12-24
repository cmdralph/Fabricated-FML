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

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;

/**
 * What NeoForge made of two real packs. Each line of a record is a jar, with tabs between: where it is, its mods with what
 * they want to load after ({@code >}) or before ({@code <}), or its module's name, and for a bundled one what the list of
 * the jar around it says. A {@code ~} marks a jar in the mods folder that is no candidate here, or what it bundles.
 */
class RecordedOrderTest {
	private static final String PLATFORM = "neoforge";

	/** The jars that are loaded here, what else is in FML's lists, and the order it gave all of them. */
	private record Recorded(List<Candidate> candidates, List<JarTree> files, JarTree platform, List<String> order) {
	}

	@ParameterizedTest
	@CsvSource({"26.1.2, 81", "26.4.1, 78"})
	void modsLoadInTheOrderNeoForgeLoadsThemIn(String version, int mods) throws IOException {
		Recorded recorded = read("neoforge-order-" + version + ".txt");
		assertEquals(mods, recorded.order().size());
		Map<String, String> fabric = new HashMap<>();
		for (JarTree file : recorded.files()) {
			if (file.game()) file.mods().forEach(one -> fabric.put(one.id(), one.version()));
		}
		List<JarTree> mixed = new ArrayList<>(recorded.files());
		Collections.shuffle(mixed, new Random(1));
		Environment environment = new Environment(true, Map.of("minecraft", version, PLATFORM, "1.0"), fabric, Map.of("javafml", "1.0"))
				.withFiles(mixed, recorded.platform());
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

	private Recorded read(String name) throws IOException {
		List<Candidate> candidates = new ArrayList<>();
		List<JarTree> files = new ArrayList<>();
		Map<String, JarTree> trees = new HashMap<>();
		try (InputStream in = getClass().getResourceAsStream(name)) {
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
				if (line.startsWith("order: ")) return new Recorded(candidates, files, trees.get(PLATFORM), List.of(line.substring("order: ".length()).split(" ")));
				String[] fields = line.split("\t");
				boolean other = fields[0].startsWith("~");
				String source = other ? fields[0].substring(1) : fields[0];
				int around = source.lastIndexOf(" > ");
				String fileName = around < 0 ? source : source.substring(around + 3);
				String flag = fields.length > 2 && (fields[2].equals("game") || fields[2].equals("library")) ? fields[2] : null;
				JarTree tree;
				if (fields[1].startsWith("module ")) {
					tree = JarTree.library(fileName, fields[1].substring("module ".length()), null, "game".equals(flag));
				} else {
					ModFile.Mod[] mods = Arrays.stream(fields[1].split(", ")).map(RecordedOrderTest::described).toArray(ModFile.Mod[]::new);
					tree = JarTree.of(fileName, List.of(mods), !"library".equals(flag));
				}
				trees.put(source, tree);
				if (around >= 0) {
					int at = flag == null ? 2 : 3;
					String[] library = fields[at].split(":", -1);
					String path = fields.length > at + 3 ? fields[at + 3] : "META-INF/jarjar/" + fileName;
					trees.get(source.substring(0, around))
							.bundle(new NestedJar(library[0], library[1], fields[at + 2], fields[at + 1], path), tree);
				} else if (other && !source.equals(PLATFORM)) {
					files.add(tree);
				}
				// What a jar that is no candidate bundles is one all the same, but in the platform's jar and a Fabric mod's.
				boolean candidate = around < 0 ? !other : !source.startsWith(PLATFORM + " > ");
				if (candidate && !tree.mods().isEmpty() && tree.game()) {
					candidates.add(new Candidate(new ModFile("javafml", "[1,)", "MIT", tree.mods(), List.of(), List.of()), source, around >= 0,
							source.split(" > ")[0], null, tree));
				}
			}
		}
		throw new IllegalStateException(name + " records no order");
	}

	/** {@code id >other <third} */
	private static ModFile.Mod described(String text) {
		String[] parts = text.split(" ");
		return mod(parts[0], "1.0", Stream.of(parts).skip(1)
				.map(one -> one.startsWith(">") ? Mods.after(one.substring(1)) : Mods.before(one.substring(1))).toArray(Dependency[]::new));
	}
}
