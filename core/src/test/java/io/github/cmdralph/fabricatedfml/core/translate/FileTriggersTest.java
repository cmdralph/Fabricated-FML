package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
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

class FileTriggersTest {
	private static final String CONDITIONS = "file:data#loader:conditions|loader:type";
	private static final String MODEL = "file:assets/models#loader";
	private static final String PACK = "file:pack.mcmeta#loader:overlays";
	private static final FileTriggers FILES = new FileTriggers(
			List.of("game/Level", "file:data/maps", "file:data/loader/modifier", CONDITIONS, MODEL, PACK));

	@TempDir
	Path folder;

	private Set<String> hit(TestJars jar) throws IOException, ArchiveException {
		return hit(jar, null);
	}

	private Set<String> hit(TestJars jar, List<String> unread) throws IOException, ArchiveException {
		Set<String> hit = new TreeSet<>();
		try (SafeArchive archive = SafeArchive.open(jar.write(folder.resolve("mod.jar")), ArchiveLimits.DEFAULTS)) {
			if (unread == null) FILES.collect(archive, hit);
			else FILES.collect(archive, hit, unread::add);
		}
		return hit;
	}

	@Test
	void aFolderOfAnyNamespace() throws IOException, ArchiveException {
		assertEquals(Set.of("file:data/maps", "file:data/loader/modifier"),
				hit(TestJars.create().text("data/a/maps/x.json", "{}").text("data/b/loader/modifier/deep/y.json", "{}")));
	}

	@Test
	void aTextInAnyFileOrInThoseOfAFolder() throws IOException, ArchiveException {
		assertEquals(Set.of(CONDITIONS), hit(TestJars.create().text("data/a/recipe/x.json", "{\"loader:conditions\": []}")));
		assertEquals(Set.of(CONDITIONS), hit(TestJars.create().text("data/a/recipe/x.json", "{\"a\": {\"loader:type\": 1}}")));
		assertEquals(Set.of(MODEL), hit(TestJars.create().text("assets/a/models/block/x.json", "{\"loader\": \"a:b\"}")));
	}

	@Test
	void aTextInThePacksOwnFile() throws IOException, ArchiveException {
		assertEquals(Set.of(PACK), hit(TestJars.create().text("pack.mcmeta", "{\"pack\": {}, \"loader:overlays\": {}}")));
		assertEquals(Set.of(), hit(TestJars.create().text("pack.mcmeta", "{\"overlays\": {}}").text("data/a/pack.mcmeta", "{\"loader:overlays\": 1}")
				.text("pack.mcmeta.json", "{\"loader:overlays\": 1}")));
	}

	@Test
	void whatLiesElsewhereDoesNotCount() throws IOException, ArchiveException {
		assertEquals(Set.of(), hit(TestJars.create().text("assets/a/maps/x.json", "{\"loader:conditions\": 1}").text("data/a/maps.json", "{}")
				.text("data/a/maps/x.txt", "loader:conditions").text("data/a/recipe/x.json", "{\"other:conditions\": []}").text("data/x.json", "{}")
				.text("assets/a/items/x.json", "{\"loader\": 1}").text("data/a/models/x.json", "{\"loader\": 1}")
				.text("assets/a/models/y.json", "{\"loaders\": 1, \"a loader\": 2, \"loader")));
	}

	@Test
	void oneFileOfAnyNamespace() throws IOException, ArchiveException {
		FileTriggers single = new FileTriggers(List.of("file:data/priorities.json"));
		Set<String> hit = new TreeSet<>();
		for (String elsewhere : List.of("data/a/x/priorities.json", "data/a/priorities.json/x.json", "data/priorities.json",
				"assets/a/priorities.json", "data/a/other_priorities.json")) {
			try (SafeArchive archive = SafeArchive.open(TestJars.create().text(elsewhere, "{}").write(folder.resolve("mod.jar")),
					ArchiveLimits.DEFAULTS)) {
				single.collect(archive, hit);
			}
			assertEquals(Set.of(), hit, elsewhere);
		}
		try (SafeArchive archive = SafeArchive.open(TestJars.create().text("data/a/priorities.json", "{}").write(folder.resolve("mod.jar")),
				ArchiveLimits.DEFAULTS)) {
			single.collect(archive, hit);
		}
		assertEquals(Set.of("file:data/priorities.json"), hit);
	}

	/** Text that doesn't compress so far that the jar is refused for it. */
	private static String noise(int length) {
		return new Random(1).ints(length, 'a', 'z').collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
	}

	@Test
	void aFileTooLargeToSearchCountsUnlessItIsAskedFor() throws IOException, ArchiveException {
		TestJars jar = TestJars.create().text("data/a/recipe/x.json", noise((1 << 20) + 1));
		assertEquals(Set.of(CONDITIONS), hit(jar));
		List<String> unread = new ArrayList<>();
		assertEquals(Set.of(), hit(jar, unread));
		assertEquals(List.of("data/a/recipe/x.json"), unread);
	}
}
