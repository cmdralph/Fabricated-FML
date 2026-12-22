package io.github.cmdralph.fabricatedfml.bridge;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.translate.JarPool;
import io.github.cmdralph.fabricatedfml.core.translate.OpenJars;
import io.github.cmdralph.fabricatedfml.core.translate.World;

/**
 * What the mods are checked against, but for one another. It stays open for a whole launch: the mods are looked at again
 * for each that can't be loaded.
 */
final class Workplace implements Closeable {
	/** What the mixins of the installed Fabric mods add to the game's classes. */
	interface FabricAdditions {
		Map<String, List<String>> of(ClassBytesSource game) throws IOException, JsonException, ReflectiveOperationException;
	}

	private final LoaderBridge loader;
	private final JarPool pool = new JarPool();
	private final LoaderBridge.Libraries classPath;
	private final OpenJars platform;
	private final ClassBytesSource game;
	private final ClassBytesSource fabricMods;
	private final ClassTweaks tweaks;
	private final Map<String, List<String>> additions;
	private final Packages packages;

	/** @param tweaks what the installed Fabric mods open in the game */
	Workplace(LoaderBridge loader, Path runtime, ClassShapes shapes, ClassTweaks tweaks, FabricAdditions fabric)
			throws IOException, JsonException, ReflectiveOperationException {
		this.loader = loader;
		classPath = loader.libraries();
		try {
			platform = open(List.of(runtime));
			SafeArchive jar = platform.get(runtime);
			if (jar == null) throw new IOException("Can't open " + runtime);
			game = shapes.over(loader.gameClasses()).memoised();
			fabricMods = loader.modClasses();
			this.tweaks = ClassTweaks.read(jar.readText("fabricated-fml/runtime.classtweaker"));
			this.tweaks.addAll(tweaks);
			Map<String, List<String>> added = additions(Json.parseObject(jar.readText("fabricated-fml/additions.json"), Integer.MAX_VALUE));
			fabric.of(game.or(classPath)).forEach((target, members) -> added.computeIfAbsent(target, key -> new ArrayList<>()).addAll(members));
			additions = shapes.withConstructors(added);
			packages = new Packages(loader::gameHasPackage, () -> Stream.of(platform.names(), classPath.names()));
		} catch (Throwable e) {
			close();
			throw e;
		}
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
