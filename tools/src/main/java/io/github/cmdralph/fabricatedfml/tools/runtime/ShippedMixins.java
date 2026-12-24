package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * The mixins of our own as they ship, those of the mod and of the runtime library: which config loads each, on which side,
 * whether that config is always loaded, and the order Mixin applies them in.
 */
final class ShippedMixins {
	static final String RUNTIME_METADATA = "fabricated-fml/runtime.json";
	private static final String METADATA = "fabric.mod.json";
	private static final String SEAMS = "fabricated-fml/seams.json";
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	private static final String PSEUDO = "Lorg/spongepowered/asm/mixin/Pseudo;";
	/** What a mixin has that names none, so most mods' have. */
	static final int PRIORITY = 1000;

	/**
	 * @param ofMod    of the mod itself, which is there also when no mod of the platform's is and no runtime library with it
	 * @param isAlways loaded whenever its jar is, and not only with a seam
	 * @param client   whether it counts on the client
	 * @param server   whether it counts on a server
	 */
	record Config(String name, Map<String, Object> json, boolean ofMod, boolean isAlways, boolean client, boolean server, int order) {
		int priority() {
			return number(json.get("priority"), PRIORITY);
		}
	}

	/**
	 * @param entry as the config lists it
	 * @param name  the mixin class, by internal name
	 * @param at    its place in what the config lists for the side
	 */
	record Mixin(Config config, String entry, String name, int priority, int at, boolean isPseudo, byte[] data) {
	}

	/** Mixin applies them by their own priority, then in the order it made them: by config, then as listed. */
	static final Comparator<Mixin> ORDER = Comparator.<Mixin>comparingInt(Mixin::priority)
			.thenComparingInt(mixin -> mixin.config().priority()).thenComparingInt(mixin -> mixin.config().order()).thenComparingInt(Mixin::at);

	private final ClassFiles mod;
	private final ClassFiles library;
	private final List<Config> configs = new ArrayList<>();
	private final List<Seams.Seam> seams;
	private final Set<String> faults = new TreeSet<>();
	private final Set<String> unchecked = new TreeSet<>();

	private ShippedMixins(ClassFiles mod, ClassFiles library, List<Seams.Seam> seams) {
		this.mod = mod;
		this.library = library;
		this.seams = seams;
	}

	/** @param seams the seams of our own as they ship, or null where the mod's files have them */
	static ShippedMixins read(ClassFiles mod, ClassFiles library, String seams) throws IOException, JsonException {
		byte[] shipped = seams == null ? mod.file(SEAMS) : null;
		if (seams == null && shipped == null) throw new IOException("The mod has no " + SEAMS);
		ShippedMixins mixins = new ShippedMixins(mod, library,
				Seams.parse(seams != null ? seams : new String(shipped, StandardCharsets.UTF_8)).all());
		mixins.metadata(mod, METADATA, mod, true);
		mixins.metadata(mod, RUNTIME_METADATA, library, false);
		for (Seams.Seam seam : mixins.seams) {
			for (String config : seam.configs()) mixins.add(config, library, false, seam.triggers().isEmpty(), true, true);
		}
		mixins.unlisted(mod);
		mixins.unlisted(library);
		return mixins;
	}

	/** The configs that Fabric Loader's metadata lists. */
	private void metadata(ClassFiles of, String path, ClassFiles files, boolean ofMod) throws IOException, JsonException {
		byte[] data = of.file(path);
		if (data == null) throw new IOException("The mod has no " + path);
		if (!(parse(data).get("mixins") instanceof List<?> list)) return;
		for (Object one : list) {
			Map<?, ?> entry = one instanceof Map<?, ?> map ? map : Map.of("config", one);
			Object environment = entry.get("environment");
			add(String.valueOf(entry.get("config")), files, ofMod, true, !"server".equals(environment), !"client".equals(environment));
		}
	}

	/** A config that several seams list counts once, as always loaded where one of them always is. */
	private void add(String name, ClassFiles files, boolean ofMod, boolean isAlways, boolean client, boolean server) throws IOException, JsonException {
		for (int i = 0; i < configs.size(); i++) {
			Config known = configs.get(i);
			if (!known.name().equals(name) || known.ofMod() != ofMod) continue;
			if (isAlways) configs.set(i, new Config(name, known.json(), ofMod, true, known.client(), known.server(), known.order()));
			return;
		}
		byte[] data = files.file(name);
		if (data == null) {
			faults.add(name + ": the config is listed, but is not in the jar");
			return;
		}
		configs.add(new Config(name, parse(data), ofMod, isAlways, client, server, configs.size()));
	}

	/** What nothing loads would do nothing in the game, and no other check would say so. */
	private void unlisted(ClassFiles files) throws IOException {
		Set<String> listed = new HashSet<>();
		Set<String> loaded = new HashSet<>();
		for (Config config : configs) {
			loaded.add(config.name());
			for (boolean client : new boolean[] {true, false}) {
				for (Object entry : entries(config, client)) listed.add(internalName(config, String.valueOf(entry)));
			}
		}
		for (String path : files.paths()) {
			if (path.endsWith(".mixins.json") && path.indexOf('/') < 0 && !loaded.contains(path)) {
				faults.add(path + ": nothing loads this config");
			}
			if (!path.startsWith("io/github/cmdralph/fabricatedfml/") || !path.contains("/mixin/") || !path.endsWith(".class")) continue;
			String name = path.substring(0, path.length() - 6);
			if (!listed.contains(name) && node(files.file(path)) instanceof ClassNode node && annotation(node, MIXIN) != null) {
				faults.add(name.replace('/', '.') + ": no config lists this mixin");
			}
		}
	}

	List<Config> configs() {
		return configs;
	}

	List<Seams.Seam> seams() {
		return seams;
	}

	/** What is wrong with a config or a mixin before anything is looked at. */
	Set<String> faults() {
		return faults;
	}

	Set<String> unchecked() {
		return unchecked;
	}

	/** The files a config and its mixins come from. */
	ClassFiles files(Config config) {
		return config.ofMod() ? mod : library;
	}

	/** The mixins a config loads on a side; what is wrong with one is noted, and it is left out. */
	List<Mixin> mixins(Config config, boolean client) throws IOException {
		if (!(client ? config.client() : config.server())) return List.of();
		List<Mixin> mixins = new ArrayList<>();
		List<?> entries = entries(config, client);
		for (int at = 0; at < entries.size(); at++) {
			String entry = String.valueOf(entries.get(at));
			String name = internalName(config, entry);
			byte[] data = files(config).read(name);
			ClassNode node = data == null ? null : node(data);
			AnnotationNode annotation = node == null ? null : annotation(node, MIXIN);
			if (annotation == null) {
				faults.add(name + ": " + config.name() + " lists it, but " + (data == null ? "the jar has no such class" : "it has no @Mixin"));
				continue;
			}
			int fallback = number(config.json().get("mixinPriority"), PRIORITY);
			mixins.add(new Mixin(config, entry, name, value(annotation, "priority") instanceof Integer priority ? priority : fallback, at,
					annotation(node, PSEUDO) != null, data));
		}
		return mixins;
	}

	/** Those every launch of a side applies: the mod's own, and with a runtime library all that are always loaded. */
	List<Mixin> always(boolean client, boolean withRuntime) throws IOException {
		List<Mixin> mixins = new ArrayList<>();
		for (Config config : configs) {
			if (config.isAlways() && (withRuntime || config.ofMod())) mixins.addAll(mixins(config, client));
		}
		return mixins;
	}

	private static List<?> entries(Config config, boolean client) {
		List<Object> entries = new ArrayList<>();
		for (String key : List.of("mixins", client ? "client" : "server")) {
			if (config.json().get(key) instanceof List<?> list) entries.addAll(list);
		}
		return entries;
	}

	private static String internalName(Config config, String entry) {
		return (config.json().get("package") + "." + entry).replace('.', '/');
	}

	/** The config's text with this mixin as the only one it lists, so that core looks at that one alone. */
	static byte[] alone(Mixin mixin) {
		Map<String, Object> json = new LinkedHashMap<>(mixin.config().json());
		json.remove("client");
		json.remove("server");
		json.remove("plugin");
		json.put("mixins", List.of(mixin.entry()));
		// So that what would make Mixin leave the mixin out counts as broken: left out, it is not applied.
		json.put("required", true);
		return Json.write(json, false).getBytes(StandardCharsets.UTF_8);
	}

	private static Map<String, Object> parse(byte[] data) throws JsonException {
		return Json.parseObject(new String(data, StandardCharsets.UTF_8));
	}

	private static int number(Object value, int fallback) {
		return value instanceof BigDecimal number ? number.intValue() : fallback;
	}

	/** Whether the class is a mixin that applies to something. */
	static boolean isMixin(byte[] data) {
		return annotation(node(data), MIXIN) != null;
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE);
		return node;
	}

	private static AnnotationNode annotation(ClassNode node, String desc) {
		for (List<AnnotationNode> annotations : java.util.Arrays.asList(node.invisibleAnnotations, node.visibleAnnotations)) {
			if (annotations == null) continue;
			for (AnnotationNode annotation : annotations) {
				if (annotation.desc.equals(desc)) return annotation;
			}
		}
		return null;
	}

	private static Object value(AnnotationNode annotation, String key) {
		if (annotation.values == null) return null;
		for (int i = 0; i < annotation.values.size(); i += 2) {
			if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
		}
		return null;
	}
}
