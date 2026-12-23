package io.github.cmdralph.fabricatedfml.bridge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.AbstractMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import net.fabricmc.loader.impl.game.patch.GameTransformer;

/**
 * The classes Fabric Loader hands its class loader in place of the game's, before any class tweaker or mixin sees them:
 * those it patched itself, which a jar of ours goes before. Loader looks a class up by its name with dots, from any thread.
 */
final class GameClasses extends AbstractMap<String, byte[]> {
	private static final String FIELD = "patchedClasses";

	private final Map<String, byte[]> loaders;
	/** Open as long as the game runs. */
	private final ZipFile jar;
	private final Map<String, ZipEntry> entries;

	private GameClasses(Map<String, byte[]> loaders, Path path) throws IOException {
		this.loaders = loaders;
		this.jar = new ZipFile(path.toFile());
		this.entries = jar.stream().filter(entry -> entry.getName().endsWith(".class")).collect(Collectors.toMap(
				entry -> entry.getName().substring(0, entry.getName().length() - ".class".length()).replace('/', '.'), entry -> entry));
	}

	/** The classes Fabric Loader patched itself, by their names with dots. */
	static Map<String, byte[]> patchedByLoader(GameTransformer transformer) throws ReflectiveOperationException {
		return Map.copyOf(field(transformer));
	}

	/**
	 * Puts the classes of a jar in place of the game's. To be called before any of them is loaded.
	 *
	 * @param isLoaded whether a class, by its name with dots, is loaded already
	 */
	static void replace(GameTransformer transformer, Path jar, Predicate<String> isLoaded) throws IOException, ReflectiveOperationException {
		Map<String, byte[]> loaders = field(transformer);
		GameClasses classes = new GameClasses(loaders, jar);
		Set<String> late = classes.entries.keySet().stream().filter(isLoaded).collect(Collectors.toCollection(TreeSet::new));
		if (!late.isEmpty()) {
			classes.jar.close();
			throw new IllegalStateException("Fabricated-FML can't change classes of the game that are loaded already: " + late);
		}
		Field field = GameTransformer.class.getDeclaredField(FIELD);
		field.setAccessible(true);
		field.set(transformer, classes);
		// A Loader that looks elsewhere would run the game without them.
		String one = classes.entries.keySet().stream().findFirst().orElse(null);
		if (one != null && transformer.transform(one) == null) throw new IllegalStateException("Fabric Loader doesn't take " + one + " from " + FIELD);
	}

	/** Loader's map, which it fills before any of this runs. */
	@SuppressWarnings("unchecked")
	private static Map<String, byte[]> field(GameTransformer transformer) throws ReflectiveOperationException {
		Field field = GameTransformer.class.getDeclaredField(FIELD);
		field.setAccessible(true);
		Object value = field.get(transformer);
		Field located = GameTransformer.class.getDeclaredField("entrypointsLocated");
		located.setAccessible(true);
		// Until then Loader hasn't patched, and it would put a new map in place of ours.
		boolean fits = located.getBoolean(transformer) && value instanceof Map<?, ?> map && map.entrySet().stream()
				.allMatch(one -> one.getKey() instanceof String name && name.indexOf('/') < 0 && one.getValue() instanceof byte[]);
		if (!fits) {
			throw new IllegalStateException("Fabric Loader's " + FIELD + " is not the classes it patched, by name: this version of Fabric Loader "
					+ "isn't one Fabricated-FML works with");
		}
		return (Map<String, byte[]>) value;
	}

	@Override
	public byte[] get(Object name) {
		ZipEntry entry = entries.get(name);
		if (entry == null) return loaders.get(name);
		try {
			return jar.getInputStream(entry).readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException("Can't read " + name + " from " + jar.getName(), e);
		}
	}

	@Override
	public boolean containsKey(Object name) {
		return entries.containsKey(name) || loaders.containsKey(name);
	}

	@Override
	public Set<Map.Entry<String, byte[]>> entrySet() {
		Map<String, byte[]> all = new HashMap<>(loaders);
		entries.keySet().forEach(name -> all.put(name, get(name)));
		return all.entrySet();
	}
}
