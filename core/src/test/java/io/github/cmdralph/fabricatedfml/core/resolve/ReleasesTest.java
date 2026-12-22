package io.github.cmdralph.fabricatedfml.core.resolve;

import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.jar;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.mod;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.shuffled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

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
