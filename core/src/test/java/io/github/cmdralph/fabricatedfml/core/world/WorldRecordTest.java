package io.github.cmdralph.fabricatedfml.core.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord.Missing;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord.Mod;

class WorldRecordTest {
	private static final Mod GEARS = new Mod("Gears", "1.2", "");
	private static final InstalledNow NOTHING = InstalledNow.of(List.of(), List.of(), List.of());

	@TempDir
	Path world;

	private static Candidate jar(String source, boolean nested, String... ids) {
		List<ModFile.Mod> mods = java.util.Arrays.stream(ids)
				.map(id -> new ModFile.Mod(id, "1.2", id.toUpperCase(java.util.Locale.ROOT), "", "", "", null, null, List.of())).toList();
		return new Candidate(new ModFile("javafml", "", "MIT", mods, List.of(), List.of()), source, nested, source.split(" > ")[0]);
	}

	private static List<String> ids(List<Missing> missing) {
		return missing.stream().map(Missing::id).toList();
	}

	private Path file() {
		return world.resolve(WorldRecord.FILE);
	}

	@Test
	void whatIsWrittenIsReadAgain() throws Exception {
		WorldRecord record = new WorldRecord(Map.of("gears", GEARS, "gearslib", new Mod("Gears Lib", "3", "gears")));
		record.write(world);
		assertEquals(record, WorldRecord.read(world));
		try (var files = Files.list(world)) {
			assertEquals(List.of(file()), files.toList(), "no temporary file is left");
		}
	}

	@Test
	void aWorldThatNeverUsedAModGetsNoFile() throws Exception {
		new WorldRecord(Map.of()).write(world);
		assertFalse(Files.exists(file()));
		assertEquals(Map.of(), WorldRecord.read(world).mods());
	}

	@Test
	void theLastModGoneIsForgottenToo() throws Exception {
		new WorldRecord(Map.of("gears", GEARS)).write(world);
		new WorldRecord(Map.of()).write(world);
		assertEquals(Map.of(), WorldRecord.read(world).mods());
	}

	@Test
	void theSameRecordIsNotWrittenAgain() throws Exception {
		WorldRecord record = new WorldRecord(Map.of("gears", GEARS));
		record.write(world);
		var before = Files.readAttributes(file(), java.nio.file.attribute.BasicFileAttributes.class).fileKey();
		record.write(world);
		assertEquals(before, Files.readAttributes(file(), java.nio.file.attribute.BasicFileAttributes.class).fileKey());
	}

	@Test
	void damagedAndHostileRecordsAreRefused() throws Exception {
		for (String text : List.of("", "{", "[]", "{\"mods\": []}", "{\"mods\": {\"Not An Id\": {}}}", "{\"mods\": {\"gears\": 1}}",
				"[".repeat(100_000), " ".repeat((1 << 20) + 1))) {
			Files.writeString(file(), text);
			assertThrows(JsonException.class, () -> WorldRecord.read(world), () -> text.substring(0, Math.min(40, text.length())));
		}
	}

	/** Such a list would keep the game busy, and be shown line by line. */
	@Test
	void moreModsThanAnyoneInstallsAreRefused() throws Exception {
		for (int count : List.of(4096, 4097)) {
			String mods = IntStream.range(0, count).mapToObj(i -> "\"a" + i + "\": {}").collect(Collectors.joining(","));
			Files.writeString(file(), "{\"mods\": {" + mods + "}}");
			if (count > 4096) assertThrows(JsonException.class, () -> WorldRecord.read(world));
			else assertEquals(count, WorldRecord.read(world).missing(NOTHING).size());
		}
	}

	@Test
	void aLinkIsNotFollowedAndNotWrittenThrough(@TempDir Path elsewhere) throws Exception {
		Path target = Files.writeString(elsewhere.resolve("target"), "{\"mods\": {}}");
		Files.createSymbolicLink(file(), target);
		assertThrows(JsonException.class, () -> WorldRecord.read(world));
		new WorldRecord(Map.of("gears", GEARS)).write(world);
		assertEquals("{\"mods\": {}}", Files.readString(target));
		assertEquals(Set.of("gears"), WorldRecord.read(world).mods().keySet());
	}

	@Test
	void textsOfAModCantBreakLines() throws IOException, JsonException {
		Files.writeString(file(), "{\"mods\": {\"gears\": {\"name\": \"a\\nb" + "x".repeat(5000) + "\", \"version\": 3}}}");
		Mod mod = WorldRecord.read(world).mods().get("gears");
		assertTrue(mod.name().startsWith("a b") && mod.name().length() < 120, mod.name());
		assertEquals("", mod.version());
	}

	@Test
	void aModThatIsGoneOrDisabledIsMissing() {
		WorldRecord record = new WorldRecord(Map.of("gears", GEARS, "pipes", new Mod("Pipes", "2", ""), "wires", new Mod("Wires", "1", "")));
		InstalledNow now = InstalledNow.of(List.of(jar("wires.jar", false, "wires")), List.of(new Rejection(jar("pipes.jar", false, "pipes"), "broken")), List.of());
		assertEquals(List.of(new Missing("gears", GEARS, "", List.of()), new Missing("pipes", new Mod("Pipes", "2", ""), "broken", List.of())), record.missing(now));
	}

	@Test
	void theFabricBuildOfAModStandsForIt() {
		WorldRecord record = new WorldRecord(Map.of("gears", GEARS, "my_lib", GEARS, "dot.lib", GEARS, "my_cool_lib", GEARS));
		assertEquals(List.of(), record.missing(NOTHING.with(Set.of("gears", "my-lib", "dot-lib", "my-cool_lib"))));
	}

	@Test
	void aBundledModGoesWithTheOneThatBringsIt() {
		Candidate gears = jar("gears.jar", false, "gears");
		Candidate bundled = jar("gears.jar > lib.jar", true, "gearslib");
		InstalledNow before = InstalledNow.of(List.of(bundled, gears), List.of(), List.of());
		WorldRecord record = new WorldRecord(before.mods());
		assertEquals("gears", before.mods().get("gearslib").in());
		assertEquals(List.of(new Missing("gears", before.mods().get("gears"), "", List.of("GEARSLIB"))), record.missing(NOTHING));
		assertEquals(List.of(), ids(record.missing(InstalledNow.of(List.of(gears), List.of(), List.of()))), "an update may drop it");
		assertEquals(List.of("gearslib"), ids(record.missing(InstalledNow.of(List.of(gears), List.of(new Rejection(bundled, "broken")), List.of()))));
	}

	@Test
	void theFabricBuildDoesNotStandForWhatTheOtherBroughtAlong() {
		WorldRecord record = new WorldRecord(Map.of("gears", GEARS, "gearslib", new Mod("Gears Lib", "3", "gears")));
		assertEquals(List.of("gearslib"), ids(record.missing(NOTHING.with(Set.of("gears")))));
		assertEquals(List.of(), record.missing(NOTHING.with(Set.of("gears", "gearslib"))));
	}

	@Test
	void ofTwoRecordsTheFirstOnesVersionsCount() {
		WorldRecord now = new WorldRecord(Map.of("gears", new Mod("Gears", "2", "")));
		WorldRecord before = new WorldRecord(Map.of("gears", GEARS, "pipes", GEARS));
		assertEquals(Map.of("gears", new Mod("Gears", "2", ""), "pipes", GEARS), now.and(before).mods());
	}

	@Test
	void whyAJarIsRefusedIsTold() {
		WorldRecord record = new WorldRecord(Map.of("gears", GEARS));
		InstalledNow known = InstalledNow.of(List.of(), List.of(), List.of(new Discovery.Refused("gears.jar", "damaged", List.of(jar("gears.jar", false, "gears")))));
		assertEquals(List.of("damaged"), record.missing(known).stream().map(Missing::reason).toList());
		assertEquals(List.of(), known.unread());
		InstalledNow unknown = InstalledNow.of(List.of(), List.of(), List.of(new Discovery.Refused("gears.jar", "damaged", List.of())));
		assertEquals(List.of(""), record.missing(unknown).stream().map(Missing::reason).toList());
		assertEquals(List.of("gears.jar: damaged"), unknown.unread());
	}

	@Test
	void aBundledJarThatCantBeReadIsNotTheAuthorsWish() {
		Candidate gears = jar("gears.jar", false, "gears");
		WorldRecord record = new WorldRecord(Map.of("gears", GEARS, "gearslib", new Mod("Gears Lib", "3", "gears")));
		InstalledNow now = InstalledNow.of(List.of(gears), List.of(), List.of(new Discovery.Refused("gears.jar > lib.jar", "damaged", List.of())));
		assertEquals(List.of("gearslib"), ids(record.missing(now)));
	}
}
