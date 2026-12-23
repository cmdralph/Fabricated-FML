package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPatch;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Jars;

class EnumPatchesTest {
	private static final String HERE = EnumPatchesTest.class.getName().replace('.', '/') + "$";
	private static final String MIXER = HERE + "Mixer";
	private static final String ENUMS = "net/neoforged/fml/common/asm/enumextension/";
	private static final String TEXT = "(Ljava/lang/String;ILjava/lang/String;)V";
	private static final String MIXED = "(Ljava/lang/String;ILjava/lang/String;L" + MIXER + ";)V";

	interface Mixer {
		int apply(int amount, long more);
	}

	/** As the game has it. */
	enum Game {
		LIGHT("light") {
			@Override
			public int mix(int amount, long more) {
				return amount;
			}
		};

		private final String name;

		Game(String name) {
			this.name = name;
		}

		public abstract int mix(int amount, long more);
	}

	/** As a platform patches it, with a new constructor. */
	enum Patched {
		LIGHT("light") {
			@Override
			public int mix(int amount, long more) {
				return amount;
			}
		};

		private final String name;
		private final Mixer mixer;

		Patched(String name) {
			this(name, (amount, more) -> amount);
		}

		Patched(String name, Mixer mixer) {
			this.mixer = mixer;
			this.name = name;
		}

		public int mix(int amount, long more) {
			return mixer.apply(amount, more);
		}
	}

	/** A patch whose body does more than ask a field. */
	enum Clever {
		LIGHT;

		private Mixer mixer;

		public int mix(int amount, long more) {
			return mixer.apply(amount + 1, more);
		}
	}

	/** A platform's enum that makes the name it is given fit for a path, and the game's. */
	enum Layer {
		ONE("one");

		private final String id;

		Layer(String id) {
			this.id = id.replaceAll(":", "/");
		}
	}

	enum PlainLayer {
		ONE("one");

		private final String id;

		PlainLayer(String id) {
			this.id = id;
		}
	}

	private static byte[] bytes(String name) {
		try (InputStream in = EnumPatchesTest.class.getResourceAsStream("/" + name + ".class")) {
			return in.readAllBytes();
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static ClassNode node(Class<?> type) {
		ClassNode node = new ClassNode();
		new ClassReader(bytes(type.getName().replace('.', '/'))).accept(node, ClassReader.SKIP_DEBUG);
		return node;
	}

	private static EnumInfo declared(int named, String... constructors) {
		return new EnumInfo(Set.of("LIGHT"), Set.of(constructors), Set.of(), -1, named, null, EnumPatch.NONE);
	}

	private static EnumPatch read(Class<?> game, Class<?> patched, Set<String> present, Set<String> fields) {
		return new EnumPatches(node(game), node(patched)).read(declared(-1, MIXED), present, fields, MIXER::equals);
	}

	@Test
	void takesOverTheBodiesAndTheConstructorOfAnEnumThatIsAbstractInTheGame() {
		EnumPatch patch = read(Game.class, Patched.class, Set.of(), Set.of("name"));
		assertEquals(new EnumPatch(List.of(new EnumPatch.Delegate("mix", "(IJ)I", "mixer", MIXER, "apply")), Map.of("mixer", "L" + MIXER + ";"),
				Map.of(MIXED, List.of("name", "mixer")), false, null), patch);
		// What the rest of the runtime adds is left to it.
		assertEquals(new EnumPatch(patch.methods(), Map.of(), Map.of(), false, null), read(Game.class, Patched.class, Set.of(MIXED), Set.of("name", "mixer")));
	}

	@Test
	void saysWhatItCannotTakeOver() {
		String start = "it is abstract, and Fabricated-FML can't give it the body of mix that NeoForge's patch does";
		assertEquals(start, read(Game.class, Clever.class, Set.of(), Set.of()).lacks());
		assertEquals(start, new EnumPatches(node(Game.class), node(Patched.class)).read(declared(-1, MIXED), Set.of(), Set.of("name"), type -> false).lacks());
		assertEquals("it is abstract", read(Game.class, Game.class, Set.of(), Set.of()).lacks());
		assertEquals(EnumPatch.NONE, read(Patched.class, Patched.class, Set.of(), Set.of()));
	}

	@Test
	void seesThatThePlatformKeepsANameAsAPath() {
		assertEquals(new EnumPatch(List.of(), Map.of(), Map.of(), true, null),
				new EnumPatches(node(PlainLayer.class), node(Layer.class)).read(declared(0, TEXT), Set.of(TEXT), Set.of("id"), type -> false));
		assertEquals(EnumPatch.NONE, new EnumPatches(node(Layer.class), node(Layer.class)).read(declared(0, TEXT), Set.of(TEXT), Set.of("id"), type -> false));
		assertEquals(EnumPatch.NONE,
				new EnumPatches(node(PlainLayer.class), node(PlainLayer.class)).read(declared(0, TEXT), Set.of(TEXT), Set.of("id"), type -> false));
	}

	/** The class under the name of the game's, as the platform's patched one is extensible. */
	private static byte[] renamed(Class<?> type, boolean extensible) {
		ClassNode node = new ClassNode();
		new ClassReader(bytes(type.getName().replace('.', '/'))).accept(new ClassRemapper(node, new SimpleRemapper(Opcodes.ASM9,
				type.getName().replace('.', '/'), "g/Shade")), 0);
		if (extensible) node.interfaces.add(ENUMS + "IExtensibleEnum");
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}

	@Test
	void listsAnAbstractEnumWithTheConstructorThatItsPatchGives() throws JsonException {
		Map<String, byte[]> game = new TreeMap<>();
		game.put("g/Shade.class", renamed(Game.class, false));
		game.put(MIXER + ".class", bytes(MIXER));
		Map<String, byte[]> patched = new TreeMap<>(game);
		patched.put("g/Shade.class", renamed(Patched.class, true));
		String listing = "{\"classes\": [{\"target\": \"g/Shade\", \"methods\": [\"g/Shade#getExtensionInfo()L" + ENUMS
				+ "ExtensionInfo;\"], \"constructors\": []}], \"left-out\": [], \"added-classes\": []}";
		EnumTable table = PlatformTables.enums(game, Jars.classes(patched), listing);
		EnumInfo info = table.enums().get("g/Shade");
		assertEquals(Set.of(), info.missing());
		assertEquals(Set.of(MIXED, TEXT), info.constructors());
		assertEquals(Map.of("mixer", "L" + MIXER + ";"), info.patch().fields());
		assertEquals(null, info.patch().lacks());
	}
}
