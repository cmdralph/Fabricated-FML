package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class DataTriggersTest {
	private static final DataTriggers DATA = new DataTriggers(List.of("game/Level", "data:maps", "data:loader/modifier", "data:loader:conditions"));

	@TempDir
	Path folder;

	private Set<String> hit(TestJars jar) throws IOException, ArchiveException {
		Set<String> hit = new TreeSet<>();
		try (SafeArchive archive = SafeArchive.open(jar.write(folder.resolve("mod.jar")), ArchiveLimits.DEFAULTS)) {
			DATA.collect(archive, hit);
		}
		return hit;
	}

	@Test
	void aFolderOfAnyNamespaceAndAKeyInAnyFile() throws IOException, ArchiveException {
		assertEquals(Set.of("data:maps", "data:loader/modifier"),
				hit(TestJars.create().text("data/a/maps/x.json", "{}").text("data/b/loader/modifier/deep/y.json", "{}")));
		assertEquals(Set.of("data:loader:conditions"), hit(TestJars.create().text("data/a/recipe/x.json", "{\"loader:conditions\": []}")));
	}

	@Test
	void whatIsNoDataFileCounts() throws IOException, ArchiveException {
		assertEquals(Set.of(), hit(TestJars.create().text("assets/a/maps/x.json", "{\"loader:conditions\": 1}").text("data/a/maps.json", "{}")
				.text("data/a/maps/x.txt", "loader:conditions").text("data/a/recipe/x.json", "{\"other:conditions\": []}").text("data/x.json", "{}")));
	}

	/** Text that doesn't compress so far that the jar is refused for it. */
	private static String noise(int length) {
		return new Random(1).ints(length, 'a', 'z').collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
	}

	@Test
	void aFileTooLargeToSearchCountsAsHavingTheKey() throws IOException, ArchiveException {
		assertEquals(Set.of("data:loader:conditions"), hit(TestJars.create().text("data/a/recipe/x.json", noise((1 << 20) + 1))));
	}
}
