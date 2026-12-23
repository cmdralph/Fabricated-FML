package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Folders of made-up jars that are settled as at a launch, one after the other with the same cache. */
abstract class SettlingFolders {
	@TempDir
	Path temp;
	final Map<String, byte[]> jars = new TreeMap<>();
	final Map<String, TestJars> made = new HashMap<>();
	TranslationCache cache;
	Settling.Outcome outcome;
	int looks;
	/** The files at the present look. */
	List<String> there = List.of();
	IntConsumer beforeLook = look -> { };
	Consumer<String> beforeRead = type -> { };
	Fence.Limits limits = Fence.Limits.DEFAULT;
	/** The Fabric mods there are, with their versions. */
	Map<String, String> fabric = Map.of();
	List<String> off = List.of();

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(temp.resolve("game"), true, true);
	}

	void add(String name, TestJars jar) throws IOException {
		jars.put(name, jar.toBytes());
		made.put(name, jar);
	}

	/** Settles some of the jars, found in this order, and returns the names of those of which something loads. */
	List<String> settle(List<String> names) throws Exception {
		TranslationFixture fixture = new TranslationFixture();
		for (String type : List.of("game/First", "game/Last")) {
			fixture.game.put(type, TranslationFixture.type(type, null, writer -> writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "I", null, null).visitEnd()));
		}
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		for (String name : names) {
			Path file = temp.resolve(name);
			if (!Files.exists(file)) Files.write(file, jars.get(name));
			discovery.add(file);
		}
		assertEquals(List.of(), discovery.refused());
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), fabric, Map.of("javafml", "3"));
		Translator translator = new Translator(TestPlatform.PLATFORM, TranslationFixture.seams(), cache, TestPlatform.parts(false), limits);
		looks = 0;
		try (JarPool pool = new JarPool()) {
			outcome = new Settling(discovery, TestPlatform.PLATFORM, environment, Map.of(), List.of(), EnumTable.EMPTY)
					.settle(off, (mods, checked, libraries, ids) -> {
				assertTrue(++looks < 1000, "it never ends");
				there = mods.stream().map(mod -> mod.candidate().source()).toList();
				beforeLook.accept(looks);
				OpenJars open = new OpenJars(Stream.concat(mods.stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList(), pool);
				ClassBytesSource game = type -> {
					beforeRead.accept(type);
					return fixture.game.get(type);
				};
				World world = new World(game, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
				return translator.translate(mods, checked, libraries, open, world, ids);
			});
		}
		return outcome.resolution().loaded().stream().map(one -> one.source()).sorted().toList();
	}

	List<String> nextLaunch() throws Exception {
		cache.finish(5);
		start();
		return settle();
	}

	List<String> settle() throws Exception {
		return settle(List.copyOf(jars.keySet()));
	}

	String reason(String source) {
		return outcome.resolution().disabled().stream().filter(one -> one.candidate().source().equals(source)).findFirst().orElseThrow().reason();
	}

	static String needs(String owner, String id, String more) {
		return "[[dependencies." + owner + "]]\nmodId = \"" + id + "\"\n" + more + "\n";
	}

	static String cantBeUsedWith(String owner, String id) {
		return needs(owner, id, "type = \"incompatible\"");
	}

	static TestJars mod(String id, String version, String toml) {
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, toml).replace("\"1.0\"", "\"" + version + "\""));
	}

	static TestJars broken(TestJars jar, String id) {
		return jar.bytes(id + "/Main.class", TranslationFixture.type(id + "/Main", "gone/Type", "Lapi/Mod;", writer -> { }));
	}

	/** Brings a version of the library "shared". */
	static TestJars bringing(TestJars jar, String version, String range) throws IOException {
		return jar.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("shared", version, "lib.jar").replace("[1,)", range))
				.bytes("lib.jar", TestJars.create().text("version", version).toBytes());
	}

	/** Bundles these mods. */
	static TestJars holding(TestJars jar, TestJars... mods) throws IOException {
		List<String> listed = new ArrayList<>();
		for (TestJars mod : mods) {
			String name = "mod" + listed.size() + ".jar";
			jar.bytes(name, mod.toBytes());
			listed.add(TranslationFixture.bundle(name, "1", name).replaceAll("^\\{\"jars\": \\[|]}$", ""));
		}
		return jar.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", listed) + "]}");
	}

	void replace(String name) {
		try {
			Path jar = temp.resolve(name);
			Files.delete(jar);
			Files.write(jar, made.get(name).text("new", "").toBytes());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
