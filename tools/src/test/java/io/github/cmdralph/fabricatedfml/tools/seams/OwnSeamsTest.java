package io.github.cmdralph.fabricatedfml.tools.seams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.tools.Main;

class OwnSeamsTest {
	private static final String WORLD = "net/minecraft/World";
	private static final String OURS = "io/github/cmdralph/fabricatedfml/neoforge/";

	@TempDir
	static Path folder;

	private static Path vanilla;
	private static Path patched;
	private static Path platform;
	private static Path listing;
	private static Path hooks;
	private static Map<String, Set<String>> needed;
	/** The triggers of each seam, by the same call. */
	private static final Map<String, List<Object>> TRIGGERS = new TreeMap<>();

	@BeforeAll
	static void run() throws Exception {
		vanilla = Compiled.jar(folder.resolve("vanilla.jar"), HookGame.vanillaJar());
		patched = Compiled.jar(folder.resolve("patched.jar"), HookGame.patchedJar());
		platform = Compiled.jar(folder.resolve("platform.jar"), HookGame.platformJar());
		List<Object> methods = new ArrayList<>();
		for (String method : List.of("make()V", "makeOther()V", "write()V", "set()V", "change()V", "helper()V", "heard()V", "plain()I", "slide(Lnet/minecraft/Block;)V")) {
			methods.add(Map.of("method", method, "kind", "changed"));
		}
		listing = Files.writeString(folder.resolve("listing.json"),
				Json.write(Map.of("classes", List.of(Map.of("class", WORLD, "side", "common", "methods", methods))), false));
		hooks = folder.resolve("hooks.json");
		Main.main(new String[] {"hookseams", "--vanilla", vanilla.toString(), "--patched", patched.toString(), "--platform", platform.toString(),
				"--listing", listing.toString(), "--out", hooks.toString()});
		needed = needed(write("ours", ours(), Map.of("a", List.of("Shadowing"), "b", List.of("Asking"), "c", List.of("Calling"), "d", List.of("Turning"),
				"e", List.of("Plain"), "f", List.of("Posting"), "g", List.of("Heard"), "always", List.of("Always"))), "a", "b", "c", "d", "e", "f", "g");
	}

	private static Map<String, String> ours() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put("org/spongepowered/asm/mixin/Mixin", "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value() default {}; String[] targets() default {}; }");
		sources.put("org/spongepowered/asm/mixin/Shadow", "package org.spongepowered.asm.mixin; public @interface Shadow {}");
		sources.put("org/spongepowered/asm/mixin/gen/Accessor", "package org.spongepowered.asm.mixin.gen; public @interface Accessor { String value(); }");
		mixin(sources, "Shadowing", "@Mixin(net.minecraft.World.class) abstract class Shadowing { @Shadow private String made; Object ours() { return made; } }");
		mixin(sources, "NoteAccess", "@Mixin(net.minecraft.World.class) public interface NoteAccess { @org.spongepowered.asm.mixin.gen.Accessor(\"note\") String ours$note(); }");
		mixin(sources, "Asking", "@Mixin(targets = \"net.minecraft.World\") abstract class Asking { Object ours() { return ((NoteAccess) (Object) this).ours$note(); } }");
		mixin(sources, "Calling", "@Mixin(net.minecraft.World.class) abstract class Calling { Object ours() { return " + OURS.replace('/', '.') + "Helper.current(); } }");
		sources.put(OURS + "Helper", "package " + packageOf(OURS) + "; public class Helper { public static Object current() { return net.neoforged.neoforge.common.State.current(); } }");
		mixin(sources, "Turning", """
				@Mixin(net.minecraft.World.class) abstract class Turning {
					@Shadow private boolean capturing;
					void ours(Runnable game) { capturing = true; game.run(); capturing = false; }
				}""");
		mixin(sources, "Plain", "@Mixin(net.minecraft.World.class) abstract class Plain { Object ours() { return \"x\"; } }");
		mixin(sources, "Posting", "@Mixin(net.minecraft.World.class) abstract class Posting { void ours() { " + post("A") + " } }");
		mixin(sources, "Heard", "@Mixin(net.minecraft.World.class) abstract class Heard { void ours() { " + post("Heard") + " } }");
		mixin(sources, "Always", "@Mixin(net.minecraft.World.class) abstract class Always { @Shadow private String made; Object ours() { return made; } }");
		return sources;
	}

	private static String post(String event) {
		return "net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event." + event + "Event());";
	}

	private static void mixin(Map<String, String> sources, String name, String text) {
		sources.put(OURS + "mixin/" + name, "package " + packageOf(OURS + "mixin/") + "; import org.spongepowered.asm.mixin.*; " + text);
	}

	private static String packageOf(String path) {
		return path.substring(0, path.length() - 1).replace('/', '.');
	}

	/** Compiles the sources into a folder, with a mixin config for each entry. */
	private static Path write(String name, Map<String, String> sources, Map<String, List<String>> configs) throws IOException {
		Path out = Files.createDirectory(folder.resolve(name));
		// The game's private fields: a mixin is compiled against its own declaration of them.
		for (Map.Entry<String, byte[]> file : HookGame.against(sources).entrySet()) {
			if (!file.getKey().startsWith(OURS)) continue;
			Files.createDirectories(out.resolve(file.getKey()).getParent());
			Files.write(out.resolve(file.getKey()), file.getValue());
		}
		for (Map.Entry<String, List<String>> config : configs.entrySet()) {
			Files.writeString(out.resolve(config.getKey() + ".mixins.json"), Json.write(Map.of("package", packageOf(OURS + "mixin/"), "mixins", config.getValue()), false),
					StandardCharsets.UTF_8);
		}
		return out;
	}

	/** The methods each seam gets, and those of the one that is always there. */
	private static Map<String, Set<String>> needed(Path ours, String... ids) throws Exception {
		List<Object> seams = new ArrayList<>();
		for (String id : ids) seams.add(Map.of("id", id, "configs", List.of(id + ".mixins.json"), "triggers", List.of("api/" + id)));
		Path file = Files.writeString(ours.resolveSibling(ours.getFileName() + "-seams.json"), Json.write(Map.of("seams", seams), false));
		Path out = ours.resolveSibling(ours.getFileName() + "-out.json");
		Main.main(new String[] {"ownseams", "--vanilla", vanilla.toString(), "--patched", patched.toString(), "--platform", platform.toString(),
				"--listing", listing.toString(), "--hooks", hooks.toString(), "--ours", ours.toString(), "--seams", file.toString(), "--out", out.toString()});
		Map<String, Set<String>> methods = new TreeMap<>();
		for (Object one : Json.asList(Json.parseObject(Files.readString(out)).get("seams"))) {
			Map<?, ?> seam = (Map<?, ?>) one;
			Set<String> own = new TreeSet<>();
			if (seam.get("methods") instanceof Map<?, ?> map) Json.asList(map.get(WORLD)).forEach(method -> own.add(String.valueOf(method)));
			methods.put(String.valueOf(seam.get("id")), own);
			TRIGGERS.put(String.valueOf(seam.get("id")), List.copyOf(Json.asList(seam.get("triggers"))));
		}
		return methods;
	}

	@Test
	void aMixinBringsTheHooksThatFillAFieldItShadows() {
		assertEquals(Set.of("make()V", "makeOther()V"), needed.get("a"));
	}

	@Test
	void anAccessorIsTheFieldItStandsFor() {
		assertEquals(Set.of("write()V"), needed.get("b"));
	}

	@Test
	void ourOwnHelpersAreFollowedIntoThePlatform() {
		assertEquals(Set.of("set()V"), needed.get("c"));
	}

	@Test
	void whoTurnsAFlagOnBringsTheHooksThatAskForIt() {
		assertEquals(Set.of("change()V"), needed.get("d"));
	}

	@Test
	void aMixinThatReliesOnNoneBringsNone() {
		assertEquals(Set.of(), needed.get("e"));
	}

	@Test
	void aSeamLoadsForWhatTheHandWrittenFileSaysAndForWhatItsMixinsPost() {
		assertEquals(List.of("api/e"), TRIGGERS.get("e"));
		assertEquals(List.of("api/f", "net/neoforged/neoforge/event/AEvent"), TRIGGERS.get("f"));
	}

	/** What the platform listens to itself serves mods that nothing tells of. */
	@Test
	void aSeamThatPostsAnEventThePlatformListensToIsAlwaysThere() {
		assertEquals(List.of(), TRIGGERS.get("g"));
	}

	@Test
	void whatMixinsOfNoSeamNeedIsAlwaysThere() {
		assertEquals(Set.of("make()V", "makeOther()V"), needed.get("runtime"));
	}

	/** A build writes the same file each time, so that nothing made from it is made anew for no reason. */
	@Test
	void writesTheKeysOfItsOwnSeamInOneOrder() throws IOException {
		assertTrue(Files.readString(folder.resolve("ours-out.json")).contains("{\"id\":\"runtime\",\"triggers\":[],\"methods\":{"));
	}

	@Test
	void refusesASeamWithAConfigThatIsntThere() throws IOException {
		Path ours = write("lost", ours(), Map.of("a", List.of("Shadowing")));
		assertTrue(assertThrows(IOException.class, () -> needed(ours, "a", "gone")).getMessage().contains("gone.mixins.json"));
	}

	@Test
	void refusesAConfigWithAMixinThatIsntThere() throws IOException {
		Path ours = write("missing", ours(), Map.of("a", List.of("Missing")));
		assertTrue(assertThrows(IOException.class, () -> needed(ours, "a")).getMessage().contains("Missing"));
	}
}
