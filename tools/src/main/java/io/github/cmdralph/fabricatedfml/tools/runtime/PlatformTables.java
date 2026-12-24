package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPatch;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;
import io.github.cmdralph.fabricatedfml.core.translate.JarTrees;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Shapes;

/**
 * Writes what the launcher must know about the platform's changes to the game: {@code data/shapes.json}, the superclasses
 * it changes, the classes it unseals or makes concrete and the classes it nests in the game's; {@code data/enums.json}, the enums it lets mods
 * add to; {@code data/calls.json}, the calls it gives other arguments; and {@code data/bundled.json}, what its own jar, the
 * first of the platform's, bundles.
 *
 * <p>Arguments: the output folder, the listing of added members, the game's patched jar, the platform's jars separated by
 * commas, the folders of generated classes separated by commas, then the game's jars.
 */
public final class PlatformTables {
	private static final String METADATA = "META-INF/neoforge.mods.toml";
	/** The platform's package for extensible enums. */
	private static final String ENUMS = "net/neoforged/fml/common/asm/enumextension/";

	/** @param unfit the classes whose new superclass takes other constructor arguments, which stay as they are */
	record Found(ClassShapes shapes, Set<String> unfit) {
	}

	private PlatformTables() {
	}

	public static void main(String[] args) throws IOException, JsonException, MetadataException {
		Path out = Path.of(args[0]);
		Map<String, byte[]> patched = Jars.read(List.of(Path.of(args[2])));
		ClassBytesSource platform = Jars.classes(Jars.read(Stream.of(args[3].split(",")).map(Path::of).toList()));
		List<Path> generated = Stream.of(args[4].split(",")).map(Path::of).toList();
		Map<String, byte[]> game = Jars.read(Stream.of(args).skip(5).map(Path::of).toList());

		String listing = Files.readString(Path.of(args[1]));
		Found found = shapes(game, Jars.classes(patched).or(platform), generated, listing);
		write(out.resolve("data/shapes.json"), found.shapes().write().getBytes(StandardCharsets.UTF_8));
		EnumTable enums = enums(game, Jars.classes(patched), listing);
		write(out.resolve("data/enums.json"), enums.write().getBytes(StandardCharsets.UTF_8));
		ChangedCalls calls = PlatformCalls.changed(game, patched);
		write(out.resolve("data/calls.json"), calls.write().getBytes(StandardCharsets.UTF_8));
		write(out.resolve("data/bundled.json"), bundled(Path.of(args[3].split(",")[0])).getBytes(StandardCharsets.UTF_8));
		System.out.println("Calls: other arguments in " + calls.methods().size() + " methods");
		System.out.println("Shapes: " + found.shapes().superclasses().size() + " superclasses, " + found.shapes().unsealed().size() + " unsealed, "
				+ found.shapes().concrete().size() + " made concrete, "
				+ found.shapes().nested().size() + " with new nested classes, not possible: "
				+ found.unfit());
		enums.enums().forEach((name, info) -> {
			if (!info.missing().isEmpty()) System.out.println("Enums: " + name + " lacks constructors " + info.missing());
			if (info.patch().lacks() != null) System.out.println("Enums: " + name + " takes no constants: " + info.patch().lacks());
		});
	}

	private static void write(Path file, byte[] data) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent());
		Files.write(file, data);
	}

	/** What the platform's jar bundles, at any depth: the order in which mods load depends on it. */
	static String bundled(Path platform) throws IOException, MetadataException {
		// Only what the jar bundles is written of it.
		JarTree root = JarTree.library("platform", "platform", null, true);
		try (SafeArchive jar = SafeArchive.open(platform, ArchiveLimits.DEFAULTS)) {
			bundled(jar, root);
		}
		return JarTrees.write(root);
	}

	private static void bundled(SafeArchive jar, JarTree into) throws IOException, MetadataException {
		String listed = jar.readText(NestedJars.METADATA_PATH);
		if (listed == null) return;
		for (NestedJar entry : NestedJars.parse(listed)) {
			byte[] data = jar.read(entry.path());
			if (data == null) throw new IOException("The platform lists the bundled jar " + entry.path() + ", which isn't there");
			Path copy = Files.write(Files.createTempFile("bundled", ".jar"), data);
			try (SafeArchive inner = SafeArchive.open(copy, ArchiveLimits.DEFAULTS)) {
				String mods = inner.readText(METADATA);
				JarTree tree = JarTrees.of(inner, entry.path().substring(entry.path().lastIndexOf('/') + 1),
						mods == null ? List.of() : JarTrees.mods(mods, null));
				into.bundle(entry, tree);
				bundled(inner, tree);
			} finally {
				Files.delete(copy);
			}
		}
	}

	/**
	 * A superclass goes in when the game's constructors can call it as they are, or when the listing of members says that
	 * the hooks replace them.
	 */
	static Found shapes(Map<String, byte[]> game, ClassBytesSource patched, List<Path> generated, String listing) throws IOException, JsonException {
		// Nothing is replaced here: what the generator can replace, the listing names.
		Shapes fitting = Shapes.of(game, patched, method -> true);
		Map<String, String> superclasses = new TreeMap<>(fitting.table().superclasses());
		superclasses.putAll(replacedSuperclasses(listing));
		Set<String> unfit = new TreeSet<>(fitting.unfit());
		unfit.removeAll(superclasses.keySet());
		// An enum mods add constants to loses the flag where they do, as core/enums does it.
		Set<String> concrete = new TreeSet<>(fitting.table().concrete());
		concrete.removeIf(name -> patched.readNode(name, ClassReader.SKIP_CODE).interfaces.contains(ENUMS + "IExtensibleEnum"));
		// The added constructors are in the files of the members.
		return new Found(new ClassShapes(superclasses, fitting.table().unsealed(), concrete, superCalls(game, patched, superclasses), Map.of(),
				nested(generated, Jars.classes(game))), unfit);
	}

	/** How each class with a new superclass calls that one where the hook on a constructor of it isn't there. */
	private static Map<String, Map<String, List<String>>> superCalls(Map<String, byte[]> game, ClassBytesSource patched,
			Map<String, String> superclasses) {
		ClassBytesSource vanilla = Jars.classes(game);
		Map<String, Map<String, List<String>>> superCalls = new TreeMap<>();
		superclasses.forEach((name, parent) -> {
			Map<String, List<String>> calls = Shapes.superCalls(vanilla.readNode(name, ClassReader.SKIP_DEBUG),
					patched.readNode(name, ClassReader.SKIP_DEBUG), patched.readNode(parent, ClassReader.SKIP_CODE));
			if (calls == null) throw new IllegalStateException("Without its hook, a constructor of " + name + " can't call one of " + parent);
			if (!calls.isEmpty()) superCalls.put(name, calls);
		});
		return superCalls;
	}

	private static Map<String, String> replacedSuperclasses(String text) throws JsonException {
		Map<String, String> superclasses = new TreeMap<>();
		if (!(Json.parseObject(text, Integer.MAX_VALUE).get("classes") instanceof List<?> classes)) throw new JsonException("The listing has no classes");
		for (Object one : classes) {
			if (one instanceof Map<?, ?> target && target.get("superclass") instanceof String parent) {
				superclasses.put(String.valueOf(target.get("target")), parent);
			}
		}
		return superclasses;
	}

	/**
	 * The game's enums that the platform makes extensible, as its patched classes say, each with the constructors that are
	 * there at runtime: the game's own, those the listing adds and those of its {@link EnumPatches patch}.
	 */
	static EnumTable enums(Map<String, byte[]> game, ClassBytesSource patched, String listing) throws JsonException {
		Map<String, List<String>> added = constructors(listing);
		Set<String> members = members(listing);
		Set<String> classes = addedClasses(listing);
		ClassBytesSource vanilla = Jars.classes(game);
		Map<String, EnumInfo> enums = new TreeMap<>();
		for (String path : game.keySet()) {
			if (!path.endsWith(".class")) continue;
			String name = path.substring(0, path.length() - ".class".length());
			ClassNode after = patched.readNode(name, ClassReader.SKIP_DEBUG);
			if (after == null || (after.access & Opcodes.ACC_ENUM) == 0 || !after.interfaces.contains(ENUMS + "IExtensibleEnum")) continue;
			// Without it, what mods add to the enum can't be told from the outside.
			String answer = name + "#getExtensionInfo()L" + ENUMS + "ExtensionInfo;";
			if (!members.contains(answer)) throw new IllegalStateException("Nothing adds " + answer);
			EnumInfo declared = EnumInfo.of(after, ENUMS);
			ClassNode before = vanilla.readNode(name, ClassReader.SKIP_DEBUG);
			EnumInfo there = EnumInfo.of(before, ENUMS);
			Set<String> present = new TreeSet<>(there.constructors());
			present.addAll(added.getOrDefault(name, List.of()));
			Set<String> fields = new TreeSet<>();
			before.fields.forEach(field -> fields.add(field.name));
			for (String member : members) {
				if (member.startsWith(name + "#") && member.indexOf('(') < 0) fields.add(member.substring(name.length() + 1, member.indexOf(':')));
			}
			EnumPatch patch = new EnumPatches(before, after).read(declared, present, fields,
					type -> classes.contains(type) || game.containsKey(type + ".class"));
			present.addAll(patch.constructors().keySet());
			Set<String> missing = new TreeSet<>(declared.constructors());
			missing.removeAll(present);
			present.retainAll(declared.constructors());
			enums.put(name, new EnumInfo(there.constants(), present, missing, declared.indexed(), declared.named(), declared.network(), patch));
		}
		return new EnumTable(ENUMS, enums);
	}

	/** The methods and fields that are added, by the generated mixins and by ours, written {@code class#member}. */
	private static Set<String> members(String text) throws JsonException {
		Map<String, Object> listing = Json.parseObject(text, Integer.MAX_VALUE);
		Set<String> members = new TreeSet<>();
		if (!(listing.get("classes") instanceof List<?> classes)) throw new JsonException("The listing has no classes");
		for (Object one : classes) {
			if (!(one instanceof Map<?, ?> target)) continue;
			for (String kind : List.of("methods", "fields")) {
				if (target.get(kind) instanceof List<?> list) list.forEach(member -> members.add(String.valueOf(member)));
			}
		}
		ByHand.of(listing).forEach((target, added) -> added.forEach(member -> members.add(target + "#" + member)));
		return members;
	}

	private static Set<String> addedClasses(String text) throws JsonException {
		Set<String> classes = new TreeSet<>();
		if (Json.parseObject(text, Integer.MAX_VALUE).get("added-classes") instanceof List<?> added) {
			for (Object one : added) {
				if (one instanceof Map<?, ?> entry && entry.get("class") instanceof String name) classes.add(name);
			}
		}
		return classes;
	}

	/**
	 * The descriptors of the added constructors by class, generated and by hand, from a listing that writes them
	 * {@code class#<init>descriptor}.
	 */
	static Map<String, List<String>> constructors(String text) throws JsonException {
		Map<String, List<String>> constructors = new TreeMap<>();
		Map<String, Object> listing = Json.parseObject(text, Integer.MAX_VALUE);
		if (!(listing.get("classes") instanceof List<?> classes)) throw new JsonException("The listing has no classes");
		for (Object one : classes) {
			if (!(one instanceof Map<?, ?> target) || !(target.get("constructors") instanceof List<?> list)) throw new JsonException("A class of the listing has no constructors");
			String prefix = target.get("target") + "#<init>";
			List<String> descriptors = new ArrayList<>();
			for (Object constructor : list) {
				if (!(constructor instanceof String key) || !key.startsWith(prefix)) throw new JsonException("Not a constructor of " + target.get("target") + ": " + constructor);
				descriptors.add(key.substring(prefix.length()));
			}
			if (!descriptors.isEmpty()) constructors.put(String.valueOf(target.get("target")), descriptors);
		}
		ByHand.of(listing).forEach((target, members) -> {
			for (String member : members) {
				if (member.startsWith("<init>")) constructors.computeIfAbsent(target, name -> new ArrayList<>()).add(member.substring("<init>".length()));
			}
		});
		return constructors;
	}

	/**
	 * The generated classes that are nested in one of the game's, by the outermost one.
	 *
	 * @param folders of class files; one that isn't there holds none
	 */
	static Map<String, List<String>> nested(List<Path> folders, ClassBytesSource game) throws IOException {
		Map<String, List<String>> nested = new TreeMap<>();
		for (Path folder : folders) {
			if (!Files.isDirectory(folder)) continue;
			List<Path> files;
			try (Stream<Path> paths = Files.walk(folder)) {
				files = paths.filter(path -> path.toString().endsWith(".class")).toList();
			}
			for (Path file : files) {
				ClassNode node = new ClassNode();
				new ClassReader(Files.readAllBytes(file)).accept(node, ClassReader.SKIP_CODE);
				if (node.nestHostClass != null && game.read(node.nestHostClass) != null) {
					nested.computeIfAbsent(node.nestHostClass, host -> new ArrayList<>()).add(node.name);
				}
			}
		}
		nested.values().forEach(Collections::sort);
		return nested;
	}
}
