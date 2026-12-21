package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/**
 * Turns the members the platform's patches add to vanilla classes into mixins that give vanilla them. Only what the
 * platform wrote itself is taken: whole declarations of the patches' own lines that repeat no vanilla code.
 */
public final class AddedMembers {
	static final String CONFIG = "fabricated-fml-members.mixins.json";
	static final String LISTING = "members.json";

	/**
	 * @param classes the class files by internal name: the mixins, their inner classes and the added classes
	 * @param config  the mixin config
	 * @param listing what was taken and what was left out
	 */
	record Result(Map<String, byte[]> classes, Map<String, Object> config, Map<String, Object> listing) {
	}

	private AddedMembers() {
	}

	static void run(Options options) throws IOException, MetadataException {
		Platform platform = new Platform(Jars.read(options.paths("vanilla")), Jars.read(List.of(options.path("server"))).keySet(),
				Jars.read(List.of(options.path("patched"))), Jars.read(List.of(options.path("neoforge"))), options.path("patches"));
		Result result = take(platform);
		write(options.path("out"), result);
		System.out.println("Members: " + result.listing().get("totals"));
	}

	static Result take(Platform platform) throws IOException {
		Map<String, byte[]> classes = new TreeMap<>();
		List<String> common = new ArrayList<>();
		List<String> client = new ArrayList<>();
		List<Map<String, Object>> targets = new ArrayList<>();
		List<LeftOut> leftOut = new ArrayList<>();
		int methods = 0;
		int fields = 0;
		for (String path : platform.vanilla.keySet()) {
			if (!path.endsWith(".class") || !platform.patched.containsKey(path)) continue;
			String name = path.substring(0, path.length() - 6);
			if (!PlatformTweaks.TWEAKABLE.test(name)) continue;
			if (NestedClasses.isNumbered(name) && NestedClasses.isSwitchMap(NestedClasses.node(platform.vanilla.get(path), ClassReader.SKIP_CODE))) {
				continue;
			}
			ClassMembers members = ClassMembers.of(platform, name);
			if (members == null) continue;
			leftOut.addAll(members.leftOut);
			if (members.isEmpty()) continue;
			classes.putAll(MixinWriter.write(members));
			String mixin = MixinWriter.name(name);
			boolean both = platform.onServer(name);
			(both ? common : client).add(mixin.substring(MixinWriter.PACKAGE.length()).replace('/', '.'));
			Map<String, Object> target = new LinkedHashMap<>();
			target.put("target", name);
			target.put("mixin", mixin);
			target.put("side", both ? "common" : "client");
			target.put("methods", members.methods.stream().map(method -> name + "#" + method.name + method.desc).sorted().toList());
			target.put("fields", members.fields.stream().map(field -> name + "#" + field.name + ":" + field.desc).sorted().toList());
			targets.add(target);
			methods += members.methods.size();
			fields += members.fields.size();
		}
		AddedClasses added = AddedClasses.of(platform);
		classes.putAll(added.files);
		leftOut.addAll(added.leftOut);
		leftOut.sort(Comparator.comparing(LeftOut::key).thenComparing(LeftOut::reason));

		Map<String, Integer> reasons = new TreeMap<>();
		leftOut.forEach(left -> reasons.merge((String) left.json().get("reason"), 1, Integer::sum));
		Map<String, Object> totals = new LinkedHashMap<>();
		totals.put("mixins", targets.size());
		totals.put("methods", methods);
		totals.put("fields", fields);
		totals.put("added-classes", added.taken.size());
		totals.put("class-files", classes.size());
		totals.put("left-out", leftOut.size());
		totals.put("left-out-by-reason", reasons);

		Map<String, Object> listing = new LinkedHashMap<>();
		listing.put("totals", totals);
		listing.put("classes", targets);
		listing.put("added-classes", added.taken.stream()
				.map(name -> Map.of("class", name, "side", platform.onServer(name) ? "common" : "client"))
				.map(AddedMembers::ordered).toList());
		listing.put("left-out", leftOut.stream().map(LeftOut::json).toList());
		return new Result(classes, config(common, client), listing);
	}

	private static Map<String, Object> ordered(Map<String, String> entry) {
		return new LinkedHashMap<>(new TreeMap<>(entry));
	}

	private static Map<String, Object> config(List<String> common, List<String> client) {
		Map<String, Object> config = new LinkedHashMap<>();
		config.put("required", true);
		config.put("minVersion", "0.8");
		config.put("package", MixinWriter.PACKAGE.substring(0, MixinWriter.PACKAGE.length() - 1).replace('/', '.'));
		config.put("compatibilityLevel", "JAVA_25");
		config.put("mixins", common.stream().sorted().toList());
		config.put("client", client.stream().sorted().toList());
		config.put("injectors", Map.of("defaultRequire", 1));
		return config;
	}

	/** Writes {@code classes/}, the mixin config and the listing; class files of an earlier run are removed first. */
	static void write(Path out, Result result) throws IOException {
		Path classes = out.resolve("classes");
		if (Files.isDirectory(classes)) {
			List<Path> old;
			try (Stream<Path> files = Files.walk(classes)) {
				old = files.filter(file -> file.toString().endsWith(".class")).toList();
			}
			for (Path file : old) Files.delete(file);
		}
		for (Map.Entry<String, byte[]> entry : result.classes().entrySet()) {
			Path file = classes.resolve(entry.getKey() + ".class");
			Files.createDirectories(file.getParent());
			Files.write(file, entry.getValue());
		}
		Files.createDirectories(out);
		Files.writeString(out.resolve(CONFIG), Json.write(result.config(), true), StandardCharsets.UTF_8);
		Files.writeString(out.resolve(LISTING), Json.write(result.listing(), true), StandardCharsets.UTF_8);
	}
}
