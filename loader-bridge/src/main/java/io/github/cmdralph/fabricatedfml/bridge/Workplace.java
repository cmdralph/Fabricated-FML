package io.github.cmdralph.fabricatedfml.bridge;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.FabricEffects;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.core.patch.HookClashes;
import io.github.cmdralph.fabricatedfml.core.patch.PatchedGame;
import io.github.cmdralph.fabricatedfml.core.translate.JarPool;
import io.github.cmdralph.fabricatedfml.core.translate.OpenJars;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;
import io.github.cmdralph.fabricatedfml.core.translate.World;

/**
 * What the mods are checked against, but for one another. It stays open for a whole launch: the mods are looked at again
 * for each that can't be loaded.
 */
final class Workplace implements Closeable {
	/** What the installed Fabric mods do to the game. */
	interface FabricLook {
		/**
		 * @param game   the game's classes before any change of ours
		 * @param others the platform, the libraries and the mods
		 */
		FabricEffects of(GamePatches patches, ClassBytesSource game, ClassBytesSource others) throws IOException, ReflectiveOperationException;
	}

	private final LoaderBridge loader;
	private final JarPool pool = new JarPool();
	private final LoaderBridge.Libraries classPath;
	private final OpenJars platform;
	private final GamePatches patches;
	/** The game's classes as Loader would load them without us. */
	private final ClassBytesSource unpatched;
	private final FabricEffects effects;
	private final ClassBytesSource game;
	private final ClassBytesSource fabricMods;
	private final ClassTweaks tweaks;
	private final Map<String, List<String>> additions;
	private final Packages packages;

	/** @param tweaks what the installed Fabric mods open in the game */
	Workplace(LoaderBridge loader, Path runtime, ClassShapes shapes, ClassTweaks tweaks, FabricLook fabric)
			throws IOException, JsonException, ReflectiveOperationException {
		this.loader = loader;
		classPath = loader.libraries();
		try {
			platform = open(List.of(runtime));
			SafeArchive jar = platform.get(runtime);
			if (jar == null) throw new IOException("Can't open " + runtime);
			fabricMods = loader.modClasses();
			unpatched = unpatched(loader);
			GamePatches all = new GamePatches(jar.entryNames(), jar::read, shapes);
			effects = fabric.of(all, unpatched, platform.or(classPath).or(fabricMods));
			patches = all.without(effects.brought()).covering(effects.hidden());
			game = patches.over(unpatched, effects.gone()).memoised();
			this.tweaks = ClassTweaks.read(jar.readText(GamePatches.TWEAKS));
			this.tweaks.addAll(tweaks);
			// What the platform itself adds is in the patched classes; these are only what mixins add, ours and Fabric mods'.
			additions = additions(Json.parseObject(jar.readText("fabricated-fml/additions.json"), Integer.MAX_VALUE));
			effects.additions().forEach((target, members) -> additions.computeIfAbsent(target, key -> new ArrayList<>()).addAll(members));
			packages = new Packages(loader::gameHasPackage, () -> Stream.of(platform.names(), classPath.names()));
		} catch (Throwable e) {
			close();
			throw e;
		}
	}

	/** The game's classes as Loader would load them without us. */
	static ClassBytesSource unpatched(LoaderBridge loader) throws ReflectiveOperationException {
		Map<String, byte[]> patchedByLoader = loader.patchedByLoader();
		ClassBytesSource patchedBefore = name -> patchedByLoader.get(name.replace('/', '.'));
		return patchedBefore.or(loader.gameClasses());
	}

	/** The methods of the game's that stay as they are for Fabric mods. */
	List<HookClashes.Clash> clashes() {
		return effects.clashes();
	}

	/** The methods that stay as they are, by class. */
	Map<String, Set<String>> kept() {
		return effects.kept();
	}

	/** The platform's additions that Fabric mods bring themselves, by class. */
	Map<String, Set<String>> brought() {
		return effects.brought();
	}

	/**
	 * The classes the game gets for these mods.
	 *
	 * @param key what tells one game and build from another
	 * @param hit what the loaded mods hit, as {@code Seams.collect} notes it
	 */
	PatchedGame patchedGame(TranslationCache cache, List<String> key, Seams seams, Set<String> hit) throws IOException {
		return PatchedGame.of(cache, key, patches, unpatched, seams, hit, effects.kept());
	}

	OpenJars open(List<Path> jars) {
		return new OpenJars(jars, pool);
	}

	/** @param mods the jars of the mods and of their libraries */
	World with(OpenJars mods) {
		return new World(game, platform.or(classPath), fabricMods.or(mods), tweaks, additions, loader::modHasPackage, packages);
	}

	static Map<String, List<String>> additions(Map<?, ?> json) {
		Map<String, List<String>> additions = new HashMap<>();
		json.forEach((target, members) -> {
			if (members instanceof List<?> list) additions.put(String.valueOf(target), new ArrayList<>(list.stream().map(String::valueOf).toList()));
		});
		return additions;
	}

	@Override
	public void close() throws IOException {
		try {
			pool.close();
		} finally {
			classPath.close();
		}
	}
}
