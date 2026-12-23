package io.github.cmdralph.fabricatedfml.core.resolve;

import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.jar;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.mod;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.shuffled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.metadata.Versions;

class ReleasesTest {
	private static final List<String> ODD = List.of("1", "1.0", "1beta", "1.0-beta", "1.a.", "1.x-", "1.x-26.3", "1alpha", "1-beta", "1.a", "1.x", "1-1", "1.0.x",
			"1--rc", "1ax26final", "2-a.1", "2.a-1");

	private static List<Candidate> copies(List<String> versions) {
		List<Candidate> copies = new ArrayList<>();
		for (int i = 0; i < versions.size(); i++) copies.add(jar("lib" + i + ".jar", false, mod("lib", versions.get(i))));
		return copies;
	}

	@Test
	void ordinaryVersionsStandAsMavenHasThem() {
		List<String> versions = List.of("1.0", "1", "1.0.0-beta.2", "1.0.0-beta.10", "1.10", "1.9", "2.0-rc1", "2.0", "26.3-1.0", "26.3-1.1", "0.9+mc26.3");
		Releases releases = Releases.of(copies(versions));
		for (String version : versions) {
			for (String other : versions) {
				assertEquals(Integer.signum(Versions.compare(version, other)), releases.compare("lib", version, other), version + " and " + other);
			}
		}
	}

	/** Whatever goes up at each step never comes back. */
	@Test
	void whatIsNewerThanWhatIsNewerIsNewer() {
		Releases releases = Releases.of(copies(ODD));
		int circles = 0;
		for (String a : ODD) {
			for (String b : ODD) {
				assertEquals(releases.compare("lib", a, b), -releases.compare("lib", b, a));
				for (String c : ODD) {
					if (Versions.compare(a, b) > 0 && Versions.compare(b, c) > 0 && Versions.compare(a, c) <= 0) circles++;
					if (releases.compare("lib", a, b) >= 0 && releases.compare("lib", b, c) >= 0) assertTrue(releases.compare("lib", a, c) >= 0, a + ", " + b + ", " + c);
				}
			}
		}
		assertTrue(circles > 0, "Maven's comparison has become an order");
	}

	/** By Maven each of the odd ones is newer than the second and older than the first. */
	@Test
	void anOddVersionDoesNotTurnTwoOthersAround() {
		for (List<String> three : List.of(List.of("1.0-beta", "1.0", "01.a."), List.of("1.1-beta", "1.1", "1.01.a.ga"), List.of("v2.0-beta", "v2.0", "02.x-"))) {
			assertEquals(-1, Releases.of(copies(three)).compare("lib", three.get(0), three.get(1)), three.toString());
		}
	}

	/** What is taken for ordinary is no more than what Maven has in one order. */
	@Test
	void amongOrdinaryVersionsThereAreNoCircles() {
		List<String> numbers = List.of("0", "1", "2", "26", "01", "10");
		List<String> words = List.of("alpha", "beta", "rc", "snapshot", "final", "ga", "sp", "x", "mc", "b", "m", "release", "neoforge", "RELEASE");
		for (long seed = 0; seed < 300; seed++) {
			Random random = new Random(seed);
			Set<String> versions = new TreeSet<>();
			while (versions.size() < 40) {
				StringBuilder version = new StringBuilder((random.nextInt(4) == 0 ? words : numbers).get(random.nextInt(6)));
				for (int i = random.nextInt(6); i > 0; i--) {
					List<String> next = random.nextInt(5) < 3 ? numbers : words;
					version.append(List.of(".", "-", "+", "", "_").get(random.nextInt(5))).append(next.get(random.nextInt(next.size())));
				}
				if (Releases.isOrdinary(version.toString())) versions.add(version.toString());
			}
			List<String> all = List.copyOf(versions);
			Releases releases = Releases.of(copies(all));
			for (String version : all) {
				for (String other : all) assertEquals(Integer.signum(Versions.compare(version, other)), releases.compare("lib", version, other), version + " and " + other);
			}
		}
	}

	@Test
	void whatRealModsHaveIsOrdinary() {
		for (String version : List.of("1.0", "26.3-0.5.1", "0.5.1+mc26.3", "1.20.1-47.2.0-beta.3", "2.0.0-rc1", "v8.0.2-1.20.1-forge", "mc26.3-6.0.8", "neoforge-1.0.40+26.2",
				"26.3.0.12-beta", "1.0.0+build.17", "3.0b7")) {
			assertTrue(Releases.isOrdinary(version), version);
		}
		for (String version : List.of("", "0", "0.0NONE", "01.a.", "1..0", "1.x-26.3", "1--rc", "1.0-0alpha", "1-final-snapshot", "1_2", "1 beta", ".1", "-1", "1-")) assertFalse(Releases.isOrdinary(version), version);
		assertFalse(Releases.isOrdinary("1" + "-1a".repeat(100_000) + "!"));
	}

	/** Comparing them would take without end, and none of them is ever used. */
	@Test
	void aVersionTooLongToCompareHasNoPlace() {
		List<String> versions = List.of("1" + "-1".repeat(200_000), "1" + "-1".repeat(200_001), "1");
		assertThrows(NullPointerException.class, () -> Releases.of(copies(versions)).compare("lib", "1", versions.get(0)));
	}

	@Test
	void theOrderDoesNotDependOnTheFiles() {
		List<Candidate> copies = copies(ODD);
		Releases releases = Releases.of(copies);
		for (long seed = 0; seed < 50; seed++) {
			Releases other = Releases.of(shuffled(copies, seed));
			String a = ODD.get(new Random(seed).nextInt(ODD.size()));
			for (String b : ODD) assertEquals(releases.compare("lib", a, b), other.compare("lib", a, b));
		}
	}
}
