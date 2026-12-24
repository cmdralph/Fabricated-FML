package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinLevel;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

class HiddenDefaultsTest {
	private static final String MOB = "game/Mob";
	private static final Map<String, byte[]> GAME = MixinFixture.classes("""
			package game;
			public class Mob {
				public String name() { return "mob"; }
			}
			""", """
			package game;
			public class Squid extends Mob {
				public String name() { return "squid"; }
			}
			""");
	private static final Map<String, byte[]> PLATFORM = MixinFixture.classes("""
			package platform;
			public interface Basic {
				default String self(int times, long more) { return ((game.Mob) this).name() + times + more; }
				default String name() { return "none"; }
				static String none() { return null; }
			}
			""", """
			package platform;
			public interface Extension extends Basic {
				default String ask() { return self(2, 3); }
			}
			""", "package game; public class Mob { public String name() { return null; } }");

	@TempDir
	Path folder;

	private static GamePatches patches() {
		byte[] tweaks = "classTweaker\tv1\tofficial\ninject-interface\tgame/Mob\tplatform/Extension\n".getBytes(StandardCharsets.UTF_8);
		return new GamePatches(List.of(GamePatches.TWEAKS), name -> name.equals(GamePatches.TWEAKS) ? tweaks : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	private static Installed mod(String target, String body) {
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("@Mixin(" + target + ".class)\nabstract class M {\n" + body + "\n}\n"),
				"package game; public class Mob { }", "package game; public class Squid extends Mob { }")
				.forEach((type, data) -> files.put(type + ".class", data));
		files.put("mod.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\"]}".getBytes(StandardCharsets.UTF_8));
		return new Installed("mod", List.of("mod.json"), null, files::get);
	}

	private static Map<String, Map<String, String>> hidden(String target, String body) throws IOException {
		return HiddenDefaults.find(List.of(mod(target, body)), GAME::get, PLATFORM::get, patches(), true);
	}

	@Test
	void findsWhatAMixinKeepsUnderTheNameOfADefaultMethod() throws IOException {
		Map<String, Map<String, String>> self = Map.of(MOB, Map.of("self(IJ)Ljava/lang/String;", "platform/Extension"));
		String hides = "private String self(int times, long more) { return null; }";
		assertEquals(self, hidden("Mob", "@Unique " + hides));
		assertEquals(self, hidden("Squid", "@Unique " + hides), "the class with the interface answers for its subclasses");
		assertEquals(self, hidden("Mob", hides));
		assertEquals(Map.of(), hidden("Mob", "@Unique private String self() { return null; }"));
		assertEquals(Map.of(), hidden("Mob", "@Unique private static String self(int times, long more) { return null; }"));
		assertEquals(Map.of(), hidden("Mob", "public String self(int times, long more) { return null; }"), "it takes the place of the default one");
		assertEquals(Map.of(), hidden("Squid", "@Unique private String name() { return null; }"), "the game's class has it");
		assertEquals(Map.of(), hidden("Mob", "@Unique private String none() { return null; }"));
	}

	/** Of a jar with copies for newer versions of Java, Mixin is given those and not the files Fabric Loader reads. */
	@Test
	void theMixinsThatJavaGivesAreTheOnesLookedAt() throws IOException {
		Installed read = mod("Mob", "@Unique private String self() { return null; }");
		Installed given = mod("Mob", "@Unique private String self(int times, long more) { return null; }");
		Installed mod = new Installed(read.name(), read.mixinConfigs(), null, read.files(), MixinLevel.LATEST, given.files());
		assertEquals(Map.of(MOB, Map.of("self(IJ)Ljava/lang/String;", "platform/Extension")),
				HiddenDefaults.find(List.of(mod), GAME::get, PLATFORM::get, patches(), true));
	}

	@Test
	void subclassesFindTheDefaultMethodAgain() throws Exception {
		TranslationCache cache = new TranslationCache(folder, true, true);
		List<Installed> mods = List.of(mod("Mob", "@Unique private String self(int times, long more) { return null; }"));
		FabricEffects effects = FabricEffects.of(cache, "fabric-mods", mods, GAME::get, PLATFORM::get, patches(), true, () -> { });
		assertEquals(effects, FabricEffects.of(cache, "fabric-mods", mods, ClassBytesSource.EMPTY, ClassBytesSource.EMPTY, patches(), true, () -> { }));

		GamePatches covering = patches().covering(effects.hidden());
		assertEquals(Set.of(MOB), covering.classes(Set.of()));
		ClassNode mob = TestRecipes.node(covering.patch(MOB, GAME.get(MOB), method -> true).bytes());
		assertEquals(1, mob.methods.stream().filter(method -> method.name.equals("self") && method.access == Opcodes.ACC_PUBLIC).count());
		mob.interfaces.add("platform/Extension"); // as Loader does
		Map<String, byte[]> classes = new HashMap<>(PLATFORM);
		classes.putAll(GAME);
		classes.put(MOB, TestRecipes.bytes(mob));
		ClassLoader loader = new ClassLoader(null) {
			@Override
			protected Class<?> findClass(String name) {
				byte[] data = classes.get(name.replace('.', '/'));
				return defineClass(name, data, 0, data.length);
			}
		};
		Object squid = loader.loadClass("game.Squid").getConstructor().newInstance();
		assertEquals("squid23", squid.getClass().getMethod("ask").invoke(squid));
	}
}
