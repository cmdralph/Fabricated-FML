package io.github.cmdralph.fabricatedfml.core.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.report.Report.Status;

class ReportTest {
	@TempDir
	Path dir;

	@Test
	void statesTheResultThenOneLinePerMod() {
		String text = new Report().header("Minecraft", "26.3").header("Side", "client").translations(2, 1)
				.mod(Status.PASSED, "zed", "1.0", "zed.jar", List.of())
				.mod(Status.UNPROVEN, "mid", "2.0", "mid.jar", List.of("a mixin could not be checked", "it uses reflection"))
				.mod(Status.DISABLED, "app", "3.0", "app.jar > inner.jar", List.of("APP needs lib, which is not installed"))
				.mod(Status.PASSED, "lib", "1", "lib.jar", List.of())
				.warning("something odd")
				.render();
		assertEquals("""
				3 mods loaded, 1 disabled

				Minecraft: 26.3
				Side: client
				Translated: 2, from the cache: 1

				Mods:
				[DISABLED] app 3.0 (app.jar > inner.jar): APP needs lib, which is not installed
				[LOADED] lib 1 (lib.jar)
				[UNPROVEN] mid 2.0 (mid.jar): a mixin could not be checked; it uses reflection
				[LOADED] zed 1.0 (zed.jar)

				Warnings:
				- something odd
				""", text);
	}

	@Test
	void anEmptyReportAndOneModReadRight() {
		assertEquals("0 mods loaded, 0 disabled\n\nTranslated: 0, from the cache: 0\n", new Report().render());
		assertTrue(new Report().mod(Status.PASSED, "a", "1", "a.jar", List.of()).render().startsWith("1 mod loaded, 0 disabled\n"));
	}

	@Test
	void aModThatTurnsOutNotToLoadIsListedAsDisabledOnce() {
		Report report = new Report().mod(Status.UNPROVEN, "gears", "1.0", "gears.jar", List.of("it uses reflection"))
				.mod(Status.PASSED, "pipes", "2", "pipes.jar", List.of()).mod(Status.DISABLED, "off", "1", "off.jar", List.of("turned off"));
		report.failed("gears", "it failed").failed("gears", "and again").failed("off", "not this").failed("unknown", "nor this");
		assertEquals("""
				1 mod loaded, 2 disabled

				Translated: 0, from the cache: 0

				Mods:
				[DISABLED] gears 1.0 (gears.jar): it failed
				[DISABLED] off 1 (off.jar): turned off
				[LOADED] pipes 2 (pipes.jar)
				""", report.render());
	}

	@Test
	void modTextCannotForgeOrFloodLines() {
		String forged = "x\n[LOADED] evil 1 (evil.jar)\r\u2028\u2029\u0085\u202E\uD800";
		String text = new Report().header(forged, forged).warning(forged)
				.mod(Status.DISABLED, forged, forged, forged, List.of(forged, "y".repeat(100_000))).render();
		assertEquals(1, text.lines().filter(line -> line.startsWith("[")).count());
		assertTrue(text.chars().noneMatch(c -> c != '\n' && (Character.isISOControl(c) || c == 0x202E || c == 0x2028 || c == 0xD800)));
		assertTrue(text.lines().allMatch(line -> line.length() < 1500));
		assertTrue(text.contains("yyy..."));
	}

	@Test
	void keepsCharactersBeyondTheBasicPlane() {
		assertTrue(new Report().warning("\uD83D\uDE00").render().contains("- \uD83D\uDE00\n"));
	}

	@Test
	void replacesTheFileUnderTheLogs() throws IOException {
		new Report().warning("first").write(dir);
		Report second = new Report().warning("second");
		second.write(dir);
		assertEquals(second.render(), Files.readString(dir.resolve("logs/fabricated-fml-report.txt")));
		try (Stream<Path> files = Files.list(dir.resolve("logs"))) {
			assertEquals(1, files.count());
		}
	}

	@Test
	void failureToWriteIsThrown() throws IOException {
		Path file = Files.writeString(dir.resolve("plain"), "");
		assertThrows(IOException.class, () -> new Report().write(file));
	}
}
