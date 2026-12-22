package io.github.cmdralph.fabricatedfml.tools.seams;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Main;

class SeamsTest {
	private static final String JOIN = "event:JoinEvent";
	private static final String TICK = "event:TickEvent";
	private static final String FRICTION = "extension:IBlockExtension.getFriction";
	private static final String CAPABILITY = "api:capabilities";

	@TempDir
	static Path folder;

	private static Path vanilla;
	private static Path patched;
	private static Path platform;
	private static Path ours;
	private static Path config;
	private static List<Path> mods;
	private static Map<String, Object> result;

	@BeforeAll
	static void run() throws Exception {
		vanilla = Compiled.jar(folder.resolve("vanilla.jar"), SeamGame.vanillaJar());
		patched = Compiled.jar(folder.resolve("patched.jar"), SeamGame.patchedJar());
		platform = Compiled.jar(folder.resolve("platform.jar"), SeamGame.platformJar());
		ours = Compiled.jar(folder.resolve("ours.jar"), SeamGame.against(SeamGame.mixins()));
		config = Files.writeString(folder.resolve("platform.json"), """
				{"clientPackages": ["net/minecraft/client/"],
				 "unsupported": {"META-INF/services/example.Coremod": "it changes classes"}}
				""");
		mods = mods();
		result = seams(mods, "seams");
	}

	private static List<Path> mods() throws IOException {
		List<Path> jars = new ArrayList<>();
		jars.add(mod("join", "void on(net.neoforged.neoforge.event.entity.JoinEvent event) {}", ""));
		jars.add(mod("above", "void on(net.neoforged.neoforge.event.entity.EntityEvent event) {}", ""));
		jars.add(mod("any", "void on(net.neoforged.bus.api.Event event) {}", ""));
		jars.add(mod("slippery", "public float getFriction(int light) { return 1; }", "extends net.minecraft.Block"));
		jars.add(mod("lookalike", "public float getFriction(int light) { return 1; }", ""));
		jars.add(mod("items", "Object key() { return net.neoforged.neoforge.capabilities.Capabilities.ITEM; }", ""));
		jars.add(mod("tags", "Object read(net.minecraft.Entity entity) { return entity.getTag(); }", ""));
		jars.add(mod("fluid", "Object make() { return new net.neoforged.neoforge.fluids.Fluids(); }", ""));

		// A mod whose listener is in a jar inside it, with a class that can't be read and a jar that isn't one.
		Map<String, byte[]> inner = classes("nested", "void on(net.neoforged.neoforge.event.tick.TickEvent.Post event) {}", "");
		Path library = Compiled.jar(folder.resolve("library.jar"), inner);
		Map<String, byte[]> outer = new LinkedHashMap<>();
		outer.put("broken/Broken.class", new byte[] {(byte) 0xCA, (byte) 0xFE, 1, 2, 3});
		outer.put("META-INF/jarjar/metadata.json", bytes("""
				{"jars": [
				 {"identifier": {"group": "g", "artifact": "a"}, "version": {"range": "[1,)", "artifactVersion": "1"},
				  "path": "META-INF/jarjar/library.jar"},
				 {"identifier": {"group": "g", "artifact": "b"}, "version": {"range": "[1,)", "artifactVersion": "1"},
				  "path": "META-INF/jarjar/damaged.jar"}]}
				"""));
		outer.put("META-INF/jarjar/library.jar", Files.readAllBytes(library));
		outer.put("META-INF/jarjar/damaged.jar", bytes("not a jar"));
		outer.put("META-INF/services/example.Coremod", bytes("example.Impl"));
		jars.add(Compiled.jar(folder.resolve("bundle.jar"), outer));
		jars.add(Files.write(folder.resolve("cut-short.jar"), bytes("PK\u0003\u0004")));
		return jars;
	}

	private static Map<String, byte[]> classes(String name, String member, String extendsClause) {
		return SeamGame.against(Map.of("mod/" + name, "package mod; public class " + name + " " + extendsClause + " { " + member + " }"));
	}

	private static Path mod(String name, String member, String extendsClause) throws IOException {
		return Compiled.jar(folder.resolve(name + ".jar"), classes(name, member, extendsClause));
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static Map<String, Object> seams(List<Path> jars, String name, String... more) throws Exception {
		Path out = folder.resolve(name + ".json");
		List<String> arguments = new ArrayList<>(List.of("seams", "--vanilla", vanilla.toString(), "--patched", patched.toString(),
				"--platform", platform.toString(), "--ours", ours.toString(), "--config", config.toString(),
				"--mods", String.join(",", jars.stream().map(Path::toString).toList()),
				"--out", out.toString(), "--markdown", folder.resolve(name + ".md").toString()));
		arguments.addAll(List.of(more));
		Main.main(arguments.toArray(String[]::new));
		return Json.parseObject(Files.readString(out));
	}

	private static Map<String, Map<?, ?>> byId() {
		return byId(result);
	}

	private static Map<String, Map<?, ?>> byId(Map<String, Object> found) {
		Map<String, Map<?, ?>> seams = new LinkedHashMap<>();
		for (Object one : Json.asList(found.get("seams"))) {
			Map<?, ?> seam = (Map<?, ?>) one;
			seams.put((String) seam.get("id"), seam);
		}
		return seams;
	}

	private static Map<?, ?> seam(String id) {
		return seam(result, id);
	}

	private static Map<?, ?> seam(Map<String, Object> found, String id) {
		Map<?, ?> seam = byId(found).get(id);
		assertTrue(seam != null, id + " is none of " + byId(found).keySet());
		return seam;
	}

	private static List<String> list(String id, String key, String field) {
		return list(result, id, key, field);
	}

	private static List<String> list(Map<String, Object> found, String id, String key, String field) {
		return Json.asList(seam(found, id).get(key)).stream().map(one -> (String) ((Map<?, ?>) one).get(field)).toList();
	}

	@Test
	void groupsAHookWithWhatPostsAndAsksIt() {
		// The bus, the post and the question whether the event was cancelled are no hooks of their own.
		assertEquals(List.of("net/neoforged/neoforge/common/Hooks.onJoin(Ljava/lang/Object;)Z"), list(JOIN, "points", "hook"));
		assertEquals(List.of("net/minecraft/Entity#join()V"), list(JOIN, "points", "at"));
		assertEquals(List.of("net/neoforged/neoforge/event/entity/JoinEvent"), list(JOIN, "triggers", "name"));
	}

	@Test
	void findsHooksInALambdaAsItsMethodsAndPutsPreAndPostTogether() {
		assertEquals(List.of("net/minecraft/Server#tickChildren(Ljava/util/List;)V", "net/minecraft/Server#tickChildren(Ljava/util/List;)V"),
				list(TICK, "points", "at"));
		assertEquals(List.of("net/neoforged/neoforge/event/tick/TickEvent$Post", "net/neoforged/neoforge/event/tick/TickEvent$Pre"),
				list(TICK, "triggers", "name"));
	}

	@Test
	void followsACallToAnOverloadThatASuperclassDeclares() {
		assertEquals(List.of("net/minecraft/Main#main()V"), list("event:BootEvent", "points", "at"));
	}

	@Test
	void findsAHookThroughAnInjectedInterfaceAndItsBlocksOverride() {
		assertEquals(List.of("net/neoforged/neoforge/common/extensions/IBlockStateExtension.getFriction(I)F"), list(FRICTION, "points", "hook"));
		assertEquals(List.of("extension", "extension"), list(FRICTION, "triggers", "type"));
		assertEquals(List.of("slippery.jar"), list(FRICTION, "reachedBy", "mod"), "a method of that name elsewhere overrides nothing");
	}

	@Test
	void findsHooksInAnOverrideThePatchesAddButNotInAMethodOfTheirOwn() {
		assertEquals(List.of("net/minecraft/Slime#getFriction()F"), list("hook:Hooks.slime", "points", "at"));
		assertTrue(!byId().containsKey("hook:Hooks.unused"), "nothing of vanilla runs a method vanilla doesn't have");
	}

	@Test
	void countsAListenerAboveAnEventButNotOfEveryEvent() {
		assertEquals(List.of("above.jar", "join.jar"), list(JOIN, "reachedBy", "mod"));
		assertEquals(List.of("bundle.jar"), list(TICK, "reachedBy", "mod"), "the jar inside a mod is part of it");
	}

	@Test
	void findsKeysApiClassesAndTheAccessorsOfAddedState() {
		assertEquals(List.of("items.jar"), list(CAPABILITY, "reachedBy", "mod"));
		assertTrue(list(CAPABILITY, "triggers", "type").contains("key"), list(CAPABILITY, "triggers", "type").toString());
		assertEquals(List.of("fluid.jar"), list("api:fluids", "reachedBy", "mod"));
		assertEquals(List.of("tags.jar"), list("member:Entity.tag", "reachedBy", "mod"));
		assertEquals(List.of("state", "state"), list("member:Entity.tag", "triggers", "type"), "both added accessors of the field");
	}

	@Test
	void takesWhatAFeaturesCodeUsesButNotAnotherFeature() {
		List<String> triggers = list("api:fluids", "triggers", "name");
		assertTrue(triggers.contains("net/neoforged/neoforge/fluids/Tank"), triggers.toString());
		assertTrue(!triggers.contains("net/neoforged/neoforge/registries/Counter"), triggers.toString());
	}

	@Test
	void saysWhatIsDoneAndOnWhichSide() {
		assertEquals("done", seam(JOIN).get("status"));
		assertEquals("part", seam(TICK).get("status"));
		assertEquals("open", seam(FRICTION).get("status"));
		assertEquals("both", seam(JOIN).get("side"));
		assertEquals("client", seam("api:fluids").get("side"));
		assertTrue(byId().values().stream().anyMatch(seam -> seam.toString().contains("status=generated")), "a member mixin sets the field");
	}

	@Test
	void countsWhatItCantReadOrTranslateAndGoesOn() {
		Map<?, ?> skipped = (Map<?, ?>) result.get("skipped");
		assertEquals(List.of("bundle.jar: broken/Broken.class"), skipped.get("classes"));
		assertEquals(List.of("bundle.jar > META-INF/jarjar/damaged.jar", "cut-short.jar"), field(skipped.get("jars"), "jar"));
		assertEquals(List.of(Map.of("mod", "bundle.jar", "reasons", List.of("it changes classes"))), result.get("unsupported"));
	}

	@Test
	void namesAModThatAddsEnumValuesAsOneItCantTranslate() throws Exception {
		Path library = Compiled.jar(folder.resolve("enum-library.jar"), Map.of("META-INF/neoforge.mods.toml", toml("enumExtensions = \"e.json\"")));
		Path outer = Compiled.jar(folder.resolve("enum-outer.jar"), Map.of(
				"META-INF/neoforge.mods.toml", toml(""),
				"META-INF/jarjar/metadata.json", bundling("library.jar"),
				"META-INF/jarjar/library.jar", Files.readAllBytes(library)));
		Path plain = Compiled.jar(folder.resolve("plain.jar"), Map.of("META-INF/neoforge.mods.toml", toml("")));

		Map<String, Object> found = seams(List.of(library, outer, plain), "enums");

		List<String> reason = List.of("it adds values to enums, which isn't supported yet");
		assertEquals(List.of(Map.of("mod", "enum-library.jar", "reasons", reason), Map.of("mod", "enum-outer.jar", "reasons", reason)),
				found.get("unsupported"));
	}

	private static byte[] toml(String line) {
		return bytes("""
				license = "MIT"
				[[mods]]
				modId = "ffmlfixture"
				%s
				""".formatted(line));
	}

	/** A list of bundled jars with these files in META-INF/jarjar. */
	private static byte[] bundling(String... files) {
		List<String> jars = new ArrayList<>();
		for (String file : files) {
			jars.add("""
					{"identifier": {"group": "g", "artifact": "%s"}, "version": {"range": "[1,)", "artifactVersion": "1"},
					 "path": "META-INF/jarjar/%s"}""".formatted(file, file));
		}
		return bytes("{\"jars\": [" + String.join(",", jars) + "]}");
	}

	@Test
	void countsAModOfDataFilesAloneOnTheSeamThatReadsThem() throws Exception {
		Path data = Compiled.jar(folder.resolve("data-only.jar"), Map.of(
				"data/m/loot_modifiers/more.json", bytes("{}"),
				"data/neoforge/data_maps/item/compostables.json", bytes("{}"),
				"data/m/neoforge/biome_modifier/ores.json", bytes("{}"),
				"data/m/neoforge/structure_modifier/spawns.json", bytes("{}"),
				"data/m/recipe/deep/stick.json", bytes("{\n  \"neoforge:conditions\": []\n}")));

		Map<String, Object> found = seams(List.of(data), "data");

		assertEquals(List.of("data-only.jar"), list(found, "api:common/loot", "reachedBy", "mod"), "the seam whose hook reads them");
		assertTrue(list(found, "api:common/loot", "triggers", "name").contains("loot_modifiers"));
		// No hook of this game reads the others, so each is a row of its own.
		for (String id : List.of("data:data_maps", "data:biome_modifier", "data:structure_modifier", "data:conditions")) {
			assertEquals(List.of("data-only.jar"), list(found, id, "reachedBy", "mod"), id);
			assertEquals(List.of(), Json.asList(seam(found, id).get("points")), id);
			assertEquals("open", seam(found, id).get("status"), id);
			assertEquals("both", seam(found, id).get("side"), id);
		}
	}

	@Test
	void countsNoDataFilesThatArentNeoForges() throws Exception {
		Path data = Compiled.jar(folder.resolve("vanilla-data.jar"), Map.of(
				"data/m/recipe/stick.json", bytes("{\"conditions\": [\"neoforge:mod_loaded\"]}"),
				"data/m/loot_modifiers.json", bytes("{}"),
				"data/m/neoforge/other/a.json", bytes("{}"),
				"data/loot_modifiers/a.json", bytes("{}"),
				"data/m/tags/loot_modifiers/a.json", bytes("{}"),
				"data/m/loot_modifiers/readme.txt", bytes("{}"),
				"assets/m/loot_modifiers/a.json", bytes("{\"neoforge:conditions\": []}")));

		Map<String, Object> found = seams(List.of(data), "vanilla-data");

		assertTrue(byId(found).values().stream().allMatch(seam -> ((Number) seam.get("mods")).intValue() == 0), byId(found).toString());
		assertTrue(byId(found).keySet().stream().noneMatch(id -> id.startsWith("data:")), "a row nothing reaches says nothing");
	}

	@Test
	void reportsADataFileTooLargeToSearch() throws Exception {
		byte[] large = new byte[(1 << 20) + 1];
		new java.util.Random(1).nextBytes(large);
		Path data = Compiled.jar(folder.resolve("large-data.jar"), Map.of("data/m/recipe/large.json", large));

		Map<String, Object> found = seams(List.of(data), "large-data");

		assertEquals(List.of("large-data.jar: data/m/recipe/large.json"), ((Map<?, ?>) found.get("skipped")).get("files"));
	}

	@Test
	void tellsAnAddedOverloadFromVanillasOwn() throws Exception {
		List<Path> jars = List.of(
				mod("vanillaCall", "void run(net.minecraft.Entity entity) { entity.mark(); }", ""),
				mod("vanillaHandle", "Runnable run(net.minecraft.Entity entity) { return entity::mark; }", ""),
				mod("addedCall", "void run(net.minecraft.Entity entity) { entity.mark(\"x\"); }", ""),
				mod("addedHandle", "java.util.function.Consumer<Object> run(net.minecraft.Entity entity) { return entity::mark; }", ""));

		Map<String, Object> found = seams(jars, "overloads");

		assertEquals(List.of("addedCall.jar", "addedHandle.jar"), list(found, "member:Entity.tag", "reachedBy", "mod"));
		assertTrue(list(found, "member:Entity.tag", "triggers", "name").contains("net/minecraft/Entity.mark(Ljava/lang/Object;)V"));
	}

	private static List<String> field(Object maps, String field) {
		return Json.asList(maps).stream().map(one -> (String) ((Map<?, ?>) one).get(field)).toList();
	}

	@Test
	void namesEachJarItCantReadWithTheReason() throws Exception {
		Path kept = Compiled.jar(folder.resolve("kept.jar"), classes("Kept", "void on(net.neoforged.neoforge.event.entity.JoinEvent e) {}", ""));
		Path holed = Compiled.jar(folder.resolve("holed.jar"), Map.of(
				"META-INF/jarjar/metadata.json", bundling("bad.jar", "gone.jar", "kept.jar"),
				"META-INF/jarjar/bad.jar", bytes("damaged"),
				"META-INF/jarjar/kept.jar", Files.readAllBytes(kept)));
		damage(holed, "META-INF/jarjar/bad.jar");
		Path deep = Compiled.jar(folder.resolve("deep.jar"), Map.of());
		for (int i = 0; i < 9; i++) {
			deep = Compiled.jar(folder.resolve("deep" + i + ".jar"), Map.of(
					"META-INF/jarjar/metadata.json", bundling("in.jar"), "META-INF/jarjar/in.jar", Files.readAllBytes(deep)));
		}
		Path unreadable = Compiled.jar(folder.resolve("toml.jar"), Map.of("META-INF/neoforge.mods.toml", bytes("license = ")));
		Path dependency = Files.write(folder.resolve("dependency.jar"), bytes("PK\u0003\u0004"));

		Map<String, Object> found = seams(List.of(holed, deep, unreadable), "unread", "--dependencies", dependency.toString());

		Object jars = ((Map<?, ?>) found.get("skipped")).get("jars");
		String tooDeep = "deep8.jar" + " > META-INF/jarjar/in.jar".repeat(9);
		assertEquals(List.of(tooDeep, "dependency.jar", "holed.jar > META-INF/jarjar/bad.jar", "holed.jar > META-INF/jarjar/gone.jar",
				"toml.jar"), field(jars, "jar"));
		List<String> reasons = field(jars, "reason");
		assertEquals("it is nested more than 8 jars deep", reasons.get(0));
		assertTrue(reasons.get(1).startsWith("Not a valid zip/jar file"), reasons.get(1));
		assertTrue(reasons.get(2).startsWith("Failed to read entry"), reasons.get(2));
		assertEquals("it is listed but isn't there", reasons.get(3));
		assertTrue(reasons.get(4).startsWith("its mods.toml"), reasons.get(4));
		assertEquals(List.of("holed.jar"), list(found, JOIN, "reachedBy", "mod"), "a jar after a damaged one is still read");
		String page = Files.readString(folder.resolve("unread.md"));
		assertTrue(page.contains("## Jars that could not be read\n\n5.\n"), page);
		assertTrue(page.contains("\n- holed.jar > META-INF/jarjar/gone.jar: it is listed but isn't there"), page);
	}

	/** Breaks an entry's compressed bytes, which the listing of the jar doesn't show. */
	private static void damage(Path jar, String entry) throws IOException {
		byte[] data = Files.readAllBytes(jar);
		// The name stands after the entry's 30 byte header, before its bytes, and later in the list of entries.
		String text = new String(data, StandardCharsets.ISO_8859_1);
		int at = text.indexOf(entry);
		while (!text.startsWith("PK\u0003\u0004", at - 30)) at = text.indexOf(entry, at + 1);
		data[at + entry.length()] = 0x07; // a block type deflate doesn't have
		Files.write(jar, data);
	}

	@Test
	void ranksByModsThenHookPointsThenId() throws IOException, JsonException {
		List<String> ids = new ArrayList<>(byId().keySet());
		assertEquals(JOIN, ids.getFirst(), "two mods reach it");
		List<Integer> counts = byId().values().stream().map(seam -> ((Number) seam.get("mods")).intValue()).toList();
		assertEquals(counts.stream().sorted((a, b) -> b - a).toList(), counts);
		String page = Files.readString(folder.resolve("seams.md"));
		assertTrue(page.contains("| 1 | `event:JoinEvent` | 2 | 1 | both | done |"), page);
		assertTrue(page.contains("## Seams no mod reaches"), page);
	}

	@Test
	void givesTheSameBytesAgain() throws Exception {
		List<Path> reversed = new ArrayList<>(mods);
		java.util.Collections.reverse(reversed);
		seams(reversed, "again");
		assertArrayEquals(Files.readAllBytes(folder.resolve("seams.json")), Files.readAllBytes(folder.resolve("again.json")));
		assertArrayEquals(Files.readAllBytes(folder.resolve("seams.md")), Files.readAllBytes(folder.resolve("again.md")));
	}

	@Test
	void refusesAConfigurationItCantRead() throws IOException {
		Path broken = Files.writeString(folder.resolve("broken.json"), "{");
		IOException thrown = assertThrows(IOException.class, () -> Main.main(new String[] {"seams", "--vanilla", vanilla.toString(),
				"--patched", patched.toString(), "--platform", platform.toString(), "--config", broken.toString(),
				"--out", folder.resolve("none.json").toString()}));
		assertTrue(thrown.getMessage().contains("broken.json"), thrown.getMessage());
	}
}
