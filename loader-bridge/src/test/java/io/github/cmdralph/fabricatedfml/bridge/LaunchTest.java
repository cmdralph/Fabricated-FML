package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.patch.FabricEffects;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;

class LaunchTest {
	/** What Fabric mods do to the game is worked out in memory: the record of it only saves the work at the next launch. */
	@Test
	void aRecordThatCantBeKeptEndsNoLaunch(@TempDir Path game) throws Exception {
		TranslationCache cache = new TranslationCache(game, true, true);
		cantBeWritten(cache);
		GamePatches patches = new GamePatches(Set.of(), name -> null, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		List<String> warnings = new ArrayList<>();
		FabricEffects effects = Launch.keptWhereItCanBe("fabric-mods-1", name -> FabricEffects.of(cache, name, List.of(), ClassBytesSource.EMPTY,
				ClassBytesSource.EMPTY, patches, true, () -> {
				}), warnings::add);
		assertNotNull(effects);
		assertEquals(1, warnings.size(), warnings.toString());
		assertTrue(warnings.get(0).contains("tmp"), warnings.get(0));
	}

	/** The disk may have been full by the time the index was to be saved. */
	@Test
	void theLibraryIsFoundWithoutTheIndex(@TempDir Path game) throws Exception {
		Path ours = Files.write(game.resolve("runtime.jar"), new byte[] {1, 2, 3});
		Path stored = Launch.runtime(new TranslationCache(game, true, true), ours, "build");
		TranslationCache next = new TranslationCache(game, true, true);
		cantBeWritten(next);
		assertEquals(stored, Launch.runtime(next, ours, "build"));
		assertEquals(stored, next.nested("build", "META-INF/fabricated-fml/runtime.jar").orElseThrow());
	}

	/** A mod that loads before the platform doesn't replace what is in the platform's resources; one after it does. */
	@Test
	void thePlatformsResourcesLieWhereItStandsAmongTheMods() {
		Map<String, List<String>> mods = new LinkedHashMap<>();
		mods.put("early", List.of("early", "early_extra"));
		mods.put("late", List.of("late"));
		assertEquals(List.of("early", "early_extra", "runtime", "late"), Launch.packs(mods, Set.of("early", "not loaded"), "runtime"));
		assertEquals(List.of("runtime", "early", "early_extra", "late"), Launch.packs(mods, Set.of(), "runtime"));
	}

	/** A file where the cache writes first: nothing can be written there, on every system and as any user. */
	private static void cantBeWritten(TranslationCache cache) throws IOException {
		Files.delete(cache.root().resolve("tmp"));
		Files.writeString(cache.root().resolve("tmp"), "in the way");
	}
}
