package io.github.cmdralph.fabricatedfml.tools.patches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.tools.LaunchChanges;
import io.github.cmdralph.fabricatedfml.tools.Main;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

/** What the platform's class processors change in the game goes into the hooks as its patches do. */
class LaunchChangesTest {
	private static final String PACKAGE = "net/neoforged/neoforge/coremods/";
	private static final String FINISH = "(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/DifficultyInstance;"
			+ "Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/SpawnGroupData;)Lnet/minecraft/world/entity/SpawnGroupData;";
	private static final Map<String, String> PROCESSORS = Map.of(PACKAGE + "ReplaceFieldWithGetterAccess", """
			package net.neoforged.neoforge.coremods;
			public class ReplaceFieldWithGetterAccess {
				public ReplaceFieldWithGetterAccess(String name, java.util.Map<String, String> getters) { }
			}
			""", PACKAGE + "Another", "package net.neoforged.neoforge.coremods; public class Another { }", PACKAGE + "MethodRedirector", """
			package net.neoforged.neoforge.coremods;
			public class MethodRedirector {
				static final java.util.List<String> REDIRECTIONS = java.util.List.of("finalizeSpawn", "%s", "finalize_spawn_targets.json");
			}
			""".formatted(FINISH));

	private static final String NAMED = "collector.add(new ReplaceFieldWithGetterAccess(\"net.minecraft.Pot\", Map.of(\"name\", \"getName\")));";

	@TempDir
	Path folder;

	/** @param making what the provider makes */
	private static byte[] jar(String making) throws IOException {
		Map<String, String> sources = new TreeMap<>(PROCESSORS);
		sources.put(PACKAGE + "Provider", """
				package net.neoforged.neoforge.coremods;
				import java.util.Map;
				public class Provider {
					public void createProcessors(Object context, java.util.List<Object> collector) {
						%s
					}
				}
				""".formatted(making));
		Map<String, byte[]> files = new TreeMap<>(Compiled.compile(sources, Map.of()));
		files.put("META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider",
				"# ours\nnet.neoforged.neoforge.coremods.Provider\n".getBytes(StandardCharsets.UTF_8));
		files.put(PACKAGE + "finalize_spawn_targets.json", "[\"net.minecraft.Summon\", \"net.minecraft.Gone\"]".getBytes(StandardCharsets.UTF_8));
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (Map.Entry<String, byte[]> file : files.entrySet()) {
				zip.putNextEntry(new ZipEntry(file.getKey()));
				zip.write(file.getValue());
			}
		}
		return bytes.toByteArray();
	}

	private static Built pot() {
		return new Built().add("net/minecraft/Pot", """
				package net.minecraft;
				public class Pot {
					private final String potted;
				+	private final java.util.function.Supplier<String> plant;
					private String name = "pot";
					public Pot(String potted) {
				-		this.potted = potted;
				+		this.potted = null;
				+		this.plant = () -> potted;
					}
					public boolean isEmpty() {
						return this.potted == "air";
					}
					public String getPotted() {
				-		return this.potted;
				+		return this.plant.get();
					}
					public String getName() { return this.name; }
					public String named() { return this.name + "!"; }
					public String plain() { return this.getName(); }
					public static boolean emptyOne() { return new Pot("air").isEmpty(); }
					public static String ownName() {
						return new Pot("air") {
							@Override
							public String getName() { return "vase"; }
						}.named();
					}
				}
				""");
	}

	@Test
	void aFieldIsReadThroughTheGetterThePlatformFills() throws Exception {
		Built built = pot().nested("coremods.jar", jar("collector.add(new ReplaceFieldWithGetterAccess(\"net.minecraft.Pot\", "
				+ "Map.of(\"potted\", \"getPotted\", \"name\", \"getName\")));")).build(folder);
		assertEquals(true, built.call("net/minecraft/Pot", "emptyOne"));
		assertTrue(built.listed("net/minecraft/Pot").stream().anyMatch(method -> method.startsWith("isEmpty()Z")), "isEmpty has a hook");
	}

	@Test
	void aSubclassWithItsOwnGetterIsAskedInPlaceOfTheField() throws Exception {
		Built built = pot().nested("coremods.jar", jar(NAMED)).build(folder);
		assertEquals("vase!", built.call("net/minecraft/Pot", "ownName"));
		List<String> listed = built.listed("net/minecraft/Pot");
		assertTrue(listed.stream().anyMatch(method -> method.startsWith("named()")), listed.toString());
		assertTrue(listed.stream().noneMatch(method -> method.startsWith("plain()") || method.startsWith("getName()")), listed.toString());
	}

	@Test
	void onlyAModWithItsOwnGetterLoadsWhatAsksIt() throws Exception {
		Map<String, String> sources = Map.of("net/minecraft/Pot", """
				package net.minecraft;
				public class Pot {
					private String name = "pot";
					public String getName() { return this.name; }
					public String named() { return this.name + "!"; }
				}
				""");
		Path game = Compiled.jar(folder.resolve("game.jar"), Compiled.compile(sources, Map.of()));
		Path platform = Compiled.jar(folder.resolve("platform.jar"), Map.of("META-INF/jarjar/coremods.jar", jar(NAMED)));
		Path listing = Files.writeString(folder.resolve("listing.json"), Json.write(Map.of("classes", List.of(Map.of("class", "net/minecraft/Pot",
				"side", "common", "methods", List.of(Map.of("method", "named()Ljava/lang/String;", "kind", "changed"))))), false));
		Path out = folder.resolve("hooks.json");
		Main.main(new String[] {"hookseams", "--vanilla", game.toString(), "--patched", game.toString(), "--platform", platform.toString(),
				"--listing", listing.toString(), "--out", out.toString()});
		Map<String, Object> built = Json.parseObject(Files.readString(out));
		assertEquals(List.of("getName()Ljava/lang/String;"), built.get("triggers"));
		assertEquals(List.of("override:Pot.getName"), Json.asList(built.get("seams")).stream().map(seam -> ((Map<?, ?>) seam).get("id")).toList());
	}

	@Test
	void aMobIsFinishedByTheEvent() throws Exception {
		Map<String, String> game = new TreeMap<>();
		for (String name : new String[] {"level/ServerLevelAccessor", "DifficultyInstance", "entity/EntitySpawnReason", "entity/SpawnGroupData"}) {
			game.put("net/minecraft/world/" + name, "package net.minecraft.world" + (name.contains("/") ? "." + name.replaceFirst("/.*", "") : "")
					+ "; public class " + name.replaceFirst(".*/", "") + " { }");
		}
		game.put("net/minecraft/world/entity/Mob", """
				package net.minecraft.world.entity;
				import net.minecraft.world.*;
				import net.minecraft.world.level.*;
				public class Mob {
					public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason reason,
							SpawnGroupData group) { return null; }
				}
				""");
		for (String name : new String[] {"Summon", "Other"}) {
			game.put("net/minecraft/" + name, """
					package net.minecraft;
					public class %s {
						public static Object summon() { return new net.minecraft.world.entity.Mob().finalizeSpawn(null, null, null, null); }
					}
					""".formatted(name));
		}
		Map<String, byte[]> classes = new TreeMap<>(Compiled.compile(game, Map.of()));
		LaunchChanges changes = LaunchChanges.of(classes, Map.of("META-INF/jarjar/coremods.jar", jar("collector.add(new MethodRedirector());")));
		assertTrue(new String(changes.classes().get("net/minecraft/Summon.class"), StandardCharsets.ISO_8859_1).contains("finalizeMobSpawn"));
		assertEquals(classes.get("net/minecraft/Other.class"), changes.classes().get("net/minecraft/Other.class"));
	}

	@Test
	void anUnknownChangeStopsTheBuild() throws Exception {
		Map<String, byte[]> none = Map.of();
		byte[] another = jar("collector.add(new Another());");
		assertTrue(assertThrows(IOException.class, () -> LaunchChanges.of(none, Map.of("META-INF/jarjar/a.jar", another))).getMessage()
				.contains("Another"));
		byte[] gone = jar("collector.add(new ReplaceFieldWithGetterAccess(\"net.minecraft.Gone\", Map.of(\"a\", \"getA\")));");
		assertTrue(assertThrows(IOException.class, () -> LaunchChanges.of(none, Map.of("META-INF/jarjar/a.jar", gone))).getMessage()
				.contains("the game doesn't have it"));
	}
}
