package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;

import io.github.cmdralph.fabricatedfml.core.access.AccessTransformer;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;

/** The platform's own access transformers and injected interfaces as one class tweaker file. */
public final class PlatformTweaks {
	static final String INTERFACES = "META-INF/injected-interfaces.json";
	/** The packages Fabric Loader applies class tweakers to. */
	private static final List<String> PACKAGES = List.of("net/minecraft/", "com/mojang/minecraft/", "com/mojang/rubydung/",
			"com/mojang/blaze3d/", "com/mojang/renderpearl/", "com/mojang/math/", "com/mojang/realmsclient/");

	public static final Predicate<String> TWEAKABLE = name -> PACKAGES.stream().anyMatch(name::startsWith);

	/** @param notes a line for each directive or interface that has no effect, or less effect than on the platform */
	record Result(ClassTweaks tweaks, List<String> notes) {
	}

	private PlatformTweaks() {
	}

	static void run(Options options) throws IOException, MetadataException {
		Result result = read(Jars.read(options.paths("vanilla")), Jars.read(List.of(options.path("neoforge"))));
		String text = result.tweaks().write("official");
		Coverage.write(options.path("out"), text);
		if (options.has("notes")) Coverage.write(options.path("notes"), String.join("\n", result.notes()) + "\n");
		Map<String, Long> counts = new TreeMap<>();
		text.lines().skip(1).forEach(line -> counts.merge(line.substring(0, line.indexOf('\t')), 1L, Long::sum));
		System.out.println("Tweaks: " + counts + ", " + result.notes().size() + " notes");
	}

	/**
	 * @param vanilla the game's files
	 * @param neoforge the platform jar's files: its {@code mods.toml}, the access transformers that names, and the list of
	 *                 injected interfaces
	 */
	static Result read(Map<String, byte[]> vanilla, Map<String, byte[]> neoforge) throws IOException, MetadataException {
		ClassTweaks tweaks = new ClassTweaks();
		List<String> notes = new ArrayList<>();
		ClassIndex game = new ClassIndex(Jars.classes(vanilla));
		for (String path : transformers(neoforge)) {
			AccessTransformer.parse(text(neoforge, path)).convert(game, TWEAKABLE, tweaks, notes);
		}
		if (neoforge.containsKey(INTERFACES)) inject(vanilla, neoforge, tweaks, notes);
		return new Result(tweaks, notes);
	}

	private static List<String> transformers(Map<String, byte[]> neoforge) throws MetadataException {
		if (!neoforge.containsKey(ModsTomlParser.NEOFORGE_PATH)) throw new MetadataException("The platform jar has no mods.toml");
		return ModsTomlParser.parse(text(neoforge, ModsTomlParser.NEOFORGE_PATH), null).accessTransformers();
	}

	private static String text(Map<String, byte[]> files, String path) throws MetadataException {
		byte[] data = files.get(path);
		if (data == null) throw new MetadataException("The platform jar has no " + path);
		return new String(data, StandardCharsets.UTF_8);
	}

	/** The interfaces the platform adds to each class, by the class's internal name, as the platform writes them. */
	static Map<String, List<String>> injected(Map<String, byte[]> neoforge) throws MetadataException {
		Map<String, List<String>> injected = new TreeMap<>();
		if (!neoforge.containsKey(INTERFACES)) return injected;
		try {
			Json.parseObject(text(neoforge, INTERFACES)).forEach((target, types) -> injected.put(target,
					Json.asList(types).stream().map(String::valueOf).toList()));
		} catch (JsonException e) {
			throw new MetadataException(INTERFACES + " can't be read: " + e.getMessage());
		}
		return injected;
	}

	private static void inject(Map<String, byte[]> vanilla, Map<String, byte[]> neoforge, ClassTweaks tweaks, List<String> notes)
			throws MetadataException {
		List<String> classes = vanilla.keySet().stream().flatMap(path -> path.endsWith(".class")
				? Stream.of(path.substring(0, path.length() - 6)) : Stream.empty()).toList();
		for (Map.Entry<String, List<String>> entry : injected(neoforge).entrySet()) {
			String target = entry.getKey();
			byte[] bytes = vanilla.get(target + ".class");
			if (!TWEAKABLE.test(target) || bytes == null) {
				notes.add("injected interface: not a class of the game: " + target);
				continue;
			}
			String signature = NestedClasses.node(bytes, ClassReader.SKIP_CODE).signature;
			for (String type : entry.getValue()) {
				try {
					tweaks.addInterface(target, InterfaceSignature.of(type, target, signature, classes));
				} catch (IllegalArgumentException e) {
					int generics = type.indexOf('<');
					tweaks.addInterface(target, generics < 0 ? type : type.substring(0, generics));
					notes.add("injected interface: " + target + " gets " + type + " without its type arguments: " + e.getMessage());
				}
			}
		}
	}
}
