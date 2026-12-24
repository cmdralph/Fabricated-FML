package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.report.Report;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery;
import io.github.cmdralph.fabricatedfml.core.world.InstalledNow;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord.Missing;

class WorldGuardTest {
	@TempDir
	Path game;
	private Path world;
	private Path settings;

	@BeforeEach
	void aWorldPlayedWithGearsAndPipes() throws IOException {
		world = Files.createDirectory(game.resolve("world"));
		settings = game.resolve("fabricated-fml.json");
		play(with("gears", "pipes"));
	}

	private static Candidate jar(String id) {
		return new Candidate(new ModFile("javafml", "", "MIT", List.of(new ModFile.Mod(id, "1", id, "", "", "", null, null, List.of())), List.of(), List.of()),
				id + ".jar", false, id + ".jar");
	}

	private WorldGuard with(String... ids) {
		return new WorldGuard(InstalledNow.of(Arrays.stream(ids).map(WorldGuardTest::jar).toList(), List.of(), List.of()), Set::of, settings);
	}

	private void play(WorldGuard guard) throws IOException {
		guard.starting(world);
		guard.started(world);
	}

	private static List<String> ids(List<Missing> missing) {
		return missing.stream().map(Missing::id).toList();
	}

	@Test
	void aWorldWithAllItsModsOpens() {
		assertTrue(with("gears", "pipes", "wires").check(world).fine());
		assertTrue(with("gears", "pipes").checkForServer(world).fine());
		assertFalse(Files.exists(settings), "no settings file is made for nothing");
	}

	@Test
	void missingModsAreFoundOnBothSides() {
		assertEquals(List.of("pipes"), ids(with("gears").check(world).missing()));
		assertEquals(List.of("pipes"), ids(with("gears").checkForServer(world).missing()));
		assertTrue(Files.exists(settings), "the owner finds the setting to change");
	}

	@Test
	void whyAModIsDisabledIsPassedOn() {
		WorldGuard guard = new WorldGuard(InstalledNow.of(List.of(jar("gears")), List.of(new Rejection(jar("pipes"), "it is broken")), List.of()), Set::of, settings);
		assertEquals(List.of("it is broken"), guard.check(world).missing().stream().map(Missing::reason).toList());
	}

	/** A mod whose language loader fails while it loads is there to Fabric Loader, but writes nothing into the world. */
	@Test
	void aModThatTurnsOutNotToLoadIsMissed() {
		WorldGuard.set(with("gears", "pipes"));
		WorldGuard.failed("pipes", "its language loader failed");
		WorldGuard.Findings found = WorldGuard.get().check(world);
		assertEquals(List.of("pipes"), ids(found.missing()));
		assertEquals(List.of("its language loader failed"), found.missing().stream().map(Missing::reason).toList());
	}

	@Test
	void aModThatFailsAsTheGameStartsIsSaidInTheReportToo(@TempDir Path game) throws IOException {
		LateFailures.watch(new Report().mod(Report.Status.PASSED, "pipes", "1", "pipes.jar", List.of()), game);
		WorldGuard.set(with("gears", "pipes"));
		LateFailures.add("pipes", "its constructor failed");
		assertTrue(Files.readString(game.resolve(Report.PATH)).contains("[DISABLED] pipes 1 (pipes.jar): its constructor failed"));
		assertEquals(List.of("pipes"), ids(WorldGuard.get().check(world).missing()));
	}

	/** The report only informs: the game starts without it, and what fails later is still said once it can be written. */
	@Test
	void aReportThatCantBeWrittenEndsNoLaunch(@TempDir Path game) throws IOException {
		Path file = Files.createDirectories(game.resolve(Report.PATH));
		Path inTheWay = Files.writeString(file.resolve("in the way"), "");
		LateFailures.watch(new Report().mod(Report.Status.PASSED, "pipes", "1", "pipes.jar", List.of()), game);
		Files.delete(inTheWay);
		Files.delete(file);
		LateFailures.add("pipes", "its constructor failed");
		assertTrue(Files.readString(file).contains("[DISABLED] pipes 1 (pipes.jar): its constructor failed"));
	}

	@Test
	void aReportThatCantBeWrittenAgainStopsNothing(@TempDir Path game) throws IOException {
		LateFailures.watch(new Report(), Files.writeString(game.resolve("plain"), ""));
		WorldGuard.set(with("gears", "pipes"));
		LateFailures.add("gears", "its constructor failed");
		assertEquals(List.of("gears"), ids(WorldGuard.get().check(world).missing()));
	}

	@Test
	void theFabricBuildStandsForAMod() {
		assertTrue(new WorldGuard(InstalledNow.of(List.of(), List.of(), List.of()), () -> Set.of("gears", "pipes"), settings).check(world).fine());
	}

	@Test
	void theSettingsConfirmForAServerOnlyAndOnlyWhatTheyName() throws IOException {
		Files.writeString(settings, "{\"confirmedMissingMods\": [\"pipes\"]}");
		WorldGuard.Findings one = with().checkForServer(world);
		assertEquals(List.of("gears"), ids(one.missing()));
		assertEquals(List.of("pipes"), ids(one.confirmed()));
		assertFalse(one.fine());
		assertTrue(with("gears").checkForServer(world).fine());
		assertFalse(with("gears").check(world).fine(), "a player is asked every time");
	}

	@Test
	void aConfirmationNobodyNeedsAnyMoreIsNamed() throws IOException {
		Files.writeString(settings, "{\"confirmedMissingMods\": [\"pipes\"]}");
		assertEquals(List.of(), with("gears").checkForServer(world).spent());
		play(with("gears"));
		assertEquals(List.of("pipes"), with("gears").checkForServer(world).spent());
		play(with("gears", "pipes"));
		assertEquals(List.of("pipes"), with("gears", "pipes").checkForServer(world).spent());
	}

	@Test
	void brokenSettingsConfirmNothingAndAreReported() throws IOException {
		Files.writeString(settings, "{\"disabledMods\": [] \"confirmedMissingMods\": [\"gears\", \"pipes\"]}");
		WorldGuard.Findings found = with().checkForServer(world);
		assertEquals(List.of("gears", "pipes"), ids(found.missing()));
		assertEquals(1, found.settings().size());
	}

	@Test
	void aDamagedRecordIsNotFine() throws IOException {
		Files.writeString(world.resolve(WorldRecord.FILE), "{");
		Files.writeString(settings, "{\"confirmedMissingMods\": [\"gears\", \"pipes\"]}");
		for (WorldGuard.Findings found : List.of(with().check(world), with().checkForServer(world))) {
			assertFalse(found.fine());
			assertTrue(found.missing().isEmpty() && found.damaged() != null);
		}
	}

	@Test
	void aStartThatFailsDoesNotUseUpTheWarning() throws IOException {
		with("gears", "wires").starting(world);
		assertEquals(List.of("pipes"), ids(with("gears", "wires").check(world).missing()));
		assertEquals(List.of("pipes", "wires"), ids(with("gears").check(world).missing()), "new mods are listed before they write into the world");
		with("gears", "wires").started(world);
		assertTrue(with("gears", "wires").check(world).fine());
	}

	@Test
	void aDamagedRecordIsReplacedOnceTheWorldIsPlayed() throws IOException {
		Files.writeString(world.resolve(WorldRecord.FILE), "{");
		with("gears").starting(world);
		assertEquals(List.of("gears"), ids(with().check(world).missing()));
	}

	@Test
	void unreadJarsAreNamedOnlyWhenTheyMayExplainSomething() {
		List<Discovery.Refused> refused = List.of(new Discovery.Refused("x.jar", "damaged", List.of()));
		assertEquals(List.of("x.jar: damaged"), new WorldGuard(InstalledNow.of(List.of(jar("gears")), List.of(), refused), Set::of, settings).check(world).unread());
		InstalledNow explained = InstalledNow.of(List.of(jar("gears")), List.of(new Rejection(jar("pipes"), "it is broken")), refused);
		assertEquals(List.of(), new WorldGuard(explained, Set::of, settings).check(world).unread());
	}
}
