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
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

/**
 * Turns the members the platform's patches add to vanilla classes, and its added constructors, into files of recipes that
 * give vanilla them before any mixin runs. Only what the platform wrote itself is taken: whole declarations of the patches'
 * own lines that repeat no vanilla code. Members our own code adds are named in a file ({@code --by-hand}), one
 * {@code class#member} a line, so that what needs them can be taken.
 */
public final class AddedMembers {
	static final String LISTING = "members.json";

	/**
	 * @param recipes the file of each class that gets members, by internal name
	 * @param classes the class files by internal name: what goes beside those classes, and the added classes
	 * @param listing what was taken, what was left out and what the class tweaker needs for what was taken
	 */
	record Result(Map<String, byte[]> recipes, Map<String, byte[]> classes, Map<String, Object> listing) {
	}

	private AddedMembers() {
	}

	static void run(Options options) throws IOException, MetadataException {
		Platform platform = new Platform(Jars.read(options.paths("vanilla")), Jars.read(List.of(options.path("server"))).keySet(),
				Jars.read(List.of(options.path("patched"))), Jars.read(List.of(options.path("neoforge"))), options.path("patches"));
		Set<String> byHand = options.has("by-hand") ? byHand(Files.readString(options.path("by-hand"))) : Set.of();
		Result result = take(platform, byHand);
		write(options.path("out"), result);
		System.out.println("Members: " + result.listing().get("totals"));
	}

	static Set<String> byHand(String text) {
		Set<String> keys = new TreeSet<>();
		text.lines().map(line -> line.replaceAll("//.*", "").strip()).filter(line -> !line.isEmpty()).forEach(line -> {
			if (line.indexOf('#') < 1 || !line.contains(":") && !line.contains("(")) throw new IllegalArgumentException("Not a class#member: " + line);
			keys.add(line);
		});
		return keys;
	}

	static Result take(Platform platform, Set<String> byHand) throws IOException {
		List<ClassMembers> found = new ArrayList<>();
		for (String path : platform.vanilla.keySet()) {
			if (!path.endsWith(".class") || !platform.patched.containsKey(path)) continue;
			String name = path.substring(0, path.length() - 6);
			if (!PlatformTweaks.TWEAKABLE.test(name)) continue;
			if (NestedClasses.isNumbered(name) && NestedClasses.isSwitchMap(NestedClasses.node(platform.vanilla.get(path), ClassReader.SKIP_CODE))) {
				continue;
			}
			ClassMembers members = ClassMembers.of(platform, name);
			if (members != null) found.add(members);
		}
		AddedClasses added = AddedClasses.of(platform);
		ClassTweaks open = Links.prune(platform, found, added, byHand);
		// The platform's access transformers are in the class tweaker already; these lines go on top.
		List<String> tweaks = open.write("official").lines().skip(1).toList();

		Map<String, byte[]> recipes = new TreeMap<>();
		Map<String, byte[]> classes = new TreeMap<>(added.files);
		List<Map<String, Object>> targets = new ArrayList<>();
		List<LeftOut> leftOut = new ArrayList<>(added.leftOut);
		int methods = 0;
		int fields = 0;
		int constructors = 0;
		for (ClassMembers members : found) {
			leftOut.addAll(members.leftOut);
			if (!members.adds()) continue;
			String name = members.vanilla.name;
			MemberRecipes.Written written = MemberRecipes.write(members);
			MemberRecipes.prove(platform, members, written);
			recipes.put(name, written.recipes());
			classes.putAll(written.helpers());
			Map<String, Object> target = new LinkedHashMap<>();
			target.put("target", name);
			target.put("side", platform.onServer(name) ? "common" : "client");
			target.put("methods", members.methods.stream().map(method -> name + "#" + method.name + method.desc).sorted().toList());
			target.put("fields", members.fields.stream().map(field -> name + "#" + field.name + ":" + field.desc).sorted().toList());
			target.put("constructors",
					members.constructors.keySet().stream().map(method -> name + "#" + method.name + method.desc).sorted().toList());
			targets.add(target);
			methods += members.methods.size();
			fields += members.fields.size();
			constructors += members.constructors.size();
		}
		leftOut.replaceAll(left -> byHand.contains(left.key()) ? new LeftOut(left.key(), LeftOut.Reason.BY_HAND, null) : left);
		leftOut.sort(Comparator.comparing(LeftOut::key).thenComparing(LeftOut::reason));

		Map<String, Integer> reasons = new TreeMap<>();
		leftOut.forEach(left -> reasons.merge((String) left.json().get("reason"), 1, Integer::sum));
		Map<String, Object> totals = new LinkedHashMap<>();
		totals.put("recipes", recipes.size());
		totals.put("methods", methods);
		totals.put("fields", fields);
		totals.put("constructors", constructors);
		totals.put("added-classes", added.taken.size());
		totals.put("class-files", classes.size());
		totals.put("tweaks", tweaks.size());
		totals.put("left-out", leftOut.size());
		totals.put("left-out-by-reason", reasons);

		Map<String, Object> listing = new LinkedHashMap<>();
		listing.put("totals", totals);
		listing.put("classes", targets);
		listing.put("added-classes", added.taken.stream()
				.map(name -> Map.of("class", name, "side", platform.onServer(name) ? "common" : "client"))
				.map(AddedMembers::ordered).toList());
		listing.put("left-out", leftOut.stream().map(LeftOut::json).toList());
		listing.put("tweaks", tweaks);
		return new Result(recipes, classes, listing);
	}

	private static Map<String, Object> ordered(Map<String, String> entry) {
		return new LinkedHashMap<>(new TreeMap<>(entry));
	}

	/** Writes {@code recipes/}, {@code classes/} and the listing; what an earlier run wrote there is removed first. */
	static void write(Path out, Result result) throws IOException {
		write(out.resolve("recipes"), ClassRecipes.SUFFIX, result.recipes());
		write(out.resolve("classes"), ".class", result.classes());
		Files.createDirectories(out);
		Files.writeString(out.resolve(LISTING), Json.write(result.listing(), true), StandardCharsets.UTF_8);
	}

	private static void write(Path folder, String suffix, Map<String, byte[]> files) throws IOException {
		if (Files.isDirectory(folder)) {
			List<Path> old;
			try (Stream<Path> all = Files.walk(folder)) {
				old = all.filter(file -> file.toString().endsWith(suffix)).toList();
			}
			for (Path file : old) Files.delete(file);
		}
		Files.createDirectories(folder);
		for (Map.Entry<String, byte[]> entry : files.entrySet()) {
			Path file = folder.resolve(entry.getKey() + suffix);
			Files.createDirectories(file.getParent());
			Files.write(file, entry.getValue());
		}
	}
}
