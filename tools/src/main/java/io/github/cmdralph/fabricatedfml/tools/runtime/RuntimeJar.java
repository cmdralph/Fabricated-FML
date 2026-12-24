package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.bytecode.Redirects;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.Additions;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

/**
 * Puts the runtime library together: our own classes, the recipes and classes generated for the game, then the platform's
 * jars as they are published, less what only its own launcher uses. Calls that need the platform's class loading go to ours
 * instead. What our mixins add to the game is listed in {@code fabricated-fml/additions.json}, for the checks of mods, and
 * what the generated files need opened is added to the class tweaker, with what our code uses of the added members from
 * outside their class.
 *
 * <p>Arguments: the output; the file of rules; the listing of the added members, then those of what else is generated,
 * separated by commas; the folders of classes and resources and single files for the top, separated by commas, a folder
 * that goes somewhere else written {@code where/=folder}; the class path the game's classes are on, separated by commas;
 * then the platform's jars.
 */
public final class RuntimeJar {
	private static final String SERVICES = "META-INF/services/";
	private static final String EXTENSIONS = "fabricated-fml.extensions.mixins.json";
	static final String ADDITIONS = "fabricated-fml/additions.json";
	private static final String TWEAKS = "fabricated-fml/runtime.classtweaker";

	private RuntimeJar() {
	}

	public static void main(String[] args) throws IOException, JsonException {
		Rules rules = Rules.parse(Files.readAllLines(Path.of(args[1])));
		Map<String, byte[]> ours = entries(args[3]);
		WrittenConstructors.convert(ours);
		OurMixins.list(ours, EXTENSIONS);
		OurMixins.openStatics(ours);
		Map<String, Object> additions = additions(ours);
		List<Map<String, Object>> listings = new ArrayList<>();
		for (String listing : args[2].split(",")) listings.add(Json.parseObject(Files.readString(Path.of(listing)), Integer.MAX_VALUE));
		requireListed(listings.get(0), additions, ours);
		requireOnce(listings.get(0), additions);
		OurMixins.requireChangeable(ByHand.of(listings.get(0)), ours);
		open(listings, ours);
		List<Path> game = Stream.of(args[4].split(",")).map(Path::of).filter(Files::isRegularFile).toList();
		open(List.of(Map.of("tweaks", OurAccess.lines(listings.get(0), ours, Jars.read(game)))), ours);
		ours.put(ADDITIONS, Json.write(additions, true).getBytes(StandardCharsets.UTF_8));
		List<Map<String, byte[]>> jars = new ArrayList<>();
		for (int i = 5; i < args.length; i++) jars.add(Jars.read(List.of(Path.of(args[i]))));
		Path out = Path.of(args[0]);
		Files.createDirectories(out.toAbsolutePath().getParent());
		DeterministicJarWriter.write(out, merge(ours, jars, rules));
	}

	/** Our files by name: those of each folder, under its place when it is given one, and single files at the top. */
	static Map<String, byte[]> entries(String list) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		for (String one : list.split(",")) {
			int equals = one.indexOf('=');
			Path path = Path.of(one.substring(equals + 1));
			if (Files.isRegularFile(path)) {
				files.put(path.getFileName().toString(), Files.readAllBytes(path));
				continue;
			}
			String place = one.substring(0, Math.max(equals, 0));
			folder(path).forEach((name, data) -> files.put(place + name, data));
		}
		return files;
	}

	/** Adds to the class tweaker what the generated files need opened beyond the platform's access transformers. */
	static void open(List<Map<String, Object>> listings, Map<String, byte[]> ours) {
		List<Object> lines = new ArrayList<>();
		for (Map<String, Object> listing : listings) {
			if (!(listing.get("tweaks") instanceof List<?> more)) throw new IllegalStateException("A listing has no tweaks");
			lines.addAll(more);
		}
		if (lines.isEmpty()) return;
		byte[] data = ours.get(TWEAKS);
		if (data == null) throw new IllegalStateException("There is no " + TWEAKS + " to add to");
		String text = new String(data, StandardCharsets.UTF_8);
		String header = text.lines().findFirst().orElse("");
		ClassTweaks tweaks = ClassTweaks.read(text);
		StringBuilder more = new StringBuilder(header).append('\n');
		lines.forEach(line -> more.append(line).append('\n'));
		tweaks.addAll(ClassTweaks.read(more.toString()));
		ours.put(TWEAKS, tweaks.write(header.substring(header.lastIndexOf('\t') + 1)).getBytes(StandardCharsets.UTF_8));
	}

	private static Map<String, byte[]> folder(Path root) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		if (!Files.isDirectory(root)) return files;
		try (Stream<Path> paths = Files.walk(root)) {
			for (Path path : paths.filter(Files::isRegularFile).toList()) {
				files.put(root.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
			}
		}
		return files;
	}

	/** The members our mixins add to the game's classes, by class, as {@code ClassIndex} takes them. */
	static Map<String, Object> additions(Map<String, byte[]> ours) {
		Map<String, TreeSet<String>> additions = new TreeMap<>();
		ours.forEach((path, data) -> {
			if (!path.endsWith(".class") || !OurMixins.isMixin(read(data))) return;
			Additions.of(path.substring(0, path.length() - ".class".length()), data).forEach((target, members) -> {
				if (!members.isEmpty()) additions.computeIfAbsent(target, key -> new TreeSet<>()).addAll(members);
			});
		});
		Map<String, Object> json = new LinkedHashMap<>();
		additions.forEach((target, members) -> json.put(target, List.copyOf(members)));
		return json;
	}

	/** The generated members, and those the generator leaves to our own code, must all be added by something of ours. */
	static void requireListed(Map<String, Object> listing, Map<String, Object> additions, Map<String, byte[]> ours) {
		List<String> missing = new ArrayList<>();
		Map<String, List<String>> byHand = ByHand.of(listing);
		Map<String, List<String>> wanted = new TreeMap<>();
		byHand.forEach((target, members) -> wanted.put(target, new ArrayList<>(members)));
		generated(listing).forEach((target, members) -> wanted.computeIfAbsent(target, name -> new ArrayList<>()).addAll(members));
		wanted.forEach((target, members) -> {
			Set<Object> there = new HashSet<>(additions.get(target) instanceof List<?> list ? list : List.of());
			byte[] recipes = ours.get(ClassRecipes.MEMBERS + target + ClassRecipes.SUFFIX);
			if (recipes != null) {
				ClassNode node = read(recipes);
				node.methods.forEach(method -> there.add(method.name + method.desc));
				// The recipes only declare a field that our own code gives its value.
				node.fields.stream().map(field -> field.name + ":" + field.desc)
						.filter(field -> !byHand.getOrDefault(target, List.of()).contains(field)).forEach(there::add);
			}
			members.stream().filter(member -> !there.contains(member)).forEach(member -> missing.add(target + "#" + member));
		});
		if (!missing.isEmpty()) throw new IllegalStateException("Nothing of ours adds " + missing);
	}

	/** What is generated must not be in our mixins too: one of the two would have no effect, or undo the other's. */
	static void requireOnce(Map<String, Object> listing, Map<String, Object> additions) {
		List<String> twice = new ArrayList<>();
		generated(listing).forEach((target, members) -> {
			if (!(additions.get(target) instanceof List<?> ours)) return;
			members.stream().filter(ours::contains).forEach(member -> twice.add(target + "#" + member));
		});
		if (!twice.isEmpty()) throw new IllegalStateException("These are generated, and our mixins add them too: " + twice);
	}

	/** The members the generator made, by class. */
	private static Map<String, List<String>> generated(Map<String, Object> listing) {
		Map<String, List<String>> generated = new TreeMap<>();
		for (Object one : (List<?>) listing.get("classes")) {
			for (String kind : List.of("methods", "fields", "constructors")) {
				for (Object key : (List<?>) ((Map<?, ?>) one).get(kind)) {
					String[] member = String.valueOf(key).split("#", 2);
					generated.computeIfAbsent(member[0], target -> new ArrayList<>()).add(member[1]);
				}
			}
		}
		return generated;
	}

	private static ClassNode read(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
		return node;
	}

	static Map<String, byte[]> merge(Map<String, byte[]> ours, List<Map<String, byte[]>> jars, Rules rules) {
		Map<String, byte[]> result = new TreeMap<>(ours);
		Map<String, TreeSet<String>> services = new TreeMap<>();
		for (Map<String, byte[]> jar : jars) {
			jar.forEach((name, data) -> {
				if (rules.drops(name)) return;
				if (name.startsWith(SERVICES)) {
					new String(data, StandardCharsets.UTF_8).lines().map(line -> line.replaceAll("#.*", "").trim()).filter(line -> !line.isEmpty())
							.forEach(line -> services.computeIfAbsent(name, key -> new TreeSet<>()).add(line));
				} else if (!result.containsKey(name)) {
					result.put(name, name.endsWith(".class") ? Redirects.apply(data, rules::redirect) : data);
				} else if (!ours.containsKey(name)) {
					throw new IllegalStateException("Two of the platform's jars have " + name);
				}
			});
		}
		services.forEach((name, lines) -> result.put(name, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8)));
		rules.requireAllUsed();
		return result;
	}
}
