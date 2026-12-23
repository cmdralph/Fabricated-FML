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
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPatch;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Writes what the launcher must know about the platform's changes to the game: {@code data/shapes.json}, the superclasses
 * it changes, the classes it unseals and the classes it nests in the game's; and {@code data/enums.json}, the enums it lets
 * mods add to.
 *
 * <p>Arguments: the output folder, the listing of added members, the game's patched jar, the platform's jars separated by
 * commas, the folders of generated classes separated by commas, then the game's jars.
 */
public final class PlatformTables {
	/** The platform's package for extensible enums. */
	private static final String ENUMS = "net/neoforged/fml/common/asm/enumextension/";

	/** @param unfit the classes whose new superclass takes other constructor arguments, which stay as they are */
	record Found(ClassShapes shapes, Set<String> unfit) {
	}

	private PlatformTables() {
	}

	public static void main(String[] args) throws IOException, JsonException {
		Path out = Path.of(args[0]);
		Map<String, byte[]> patched = Jars.read(List.of(Path.of(args[2])));
		ClassBytesSource platform = Jars.classes(Jars.read(Stream.of(args[3].split(",")).map(Path::of).toList()));
		List<Path> generated = Stream.of(args[4].split(",")).map(Path::of).toList();
		Map<String, byte[]> game = Jars.read(Stream.of(args).skip(5).map(Path::of).toList());

		String listing = Files.readString(Path.of(args[1]));
		Found found = shapes(game, Jars.classes(patched).or(platform), generated);
		write(out.resolve("data/shapes.json"), found.shapes().write().getBytes(StandardCharsets.UTF_8));
		EnumTable enums = enums(game, Jars.classes(patched), listing);
		write(out.resolve("data/enums.json"), enums.write().getBytes(StandardCharsets.UTF_8));
		System.out.println("Shapes: " + found.shapes().superclasses().size() + " superclasses, " + found.shapes().unsealed().size() + " unsealed, "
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

	static Found shapes(Map<String, byte[]> game, ClassBytesSource patched, List<Path> generated) throws IOException {
		Map<String, String> superclasses = new TreeMap<>();
		Set<String> unsealed = new TreeSet<>();
		Set<String> unfit = new TreeSet<>();
		ClassBytesSource vanilla = Jars.classes(game);
		for (String path : game.keySet()) {
			// The platform's extra anonymous classes shift the numbers of the game's: the same name isn't the same class.
			if (!path.endsWith(".class") || path.matches(".*\\$\\d+\\.class")) continue;
			String name = path.substring(0, path.length() - ".class".length());
			ClassNode before = vanilla.readNode(name, ClassReader.SKIP_DEBUG);
			ClassNode after = patched.readNode(name, ClassReader.SKIP_CODE);
			if (before == null || after == null || before.superName == null) continue;
			if (before.permittedSubclasses != null && after.permittedSubclasses == null) unsealed.add(name);
			if (before.superName.equals(after.superName)) continue;
			if (fits(before, patched.readNode(after.superName, ClassReader.SKIP_CODE))) superclasses.put(name, after.superName);
			else unfit.add(name);
		}
		// The added constructors are in the files of the members.
		return new Found(new ClassShapes(superclasses, unsealed, Map.of(), nested(generated, vanilla)), unfit);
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

	/** Whether every constructor of the class can call the new superclass's instead of the old one's. */
	private static boolean fits(ClassNode node, ClassNode parent) {
		if (parent == null) return false;
		for (MethodNode method : node.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodInsnNode call = ClassShapes.superCall(method, node.superName);
			if (call != null && parent.methods.stream().noneMatch(one -> one.name.equals("<init>") && one.desc.equals(call.desc) && (one.access & Opcodes.ACC_PRIVATE) == 0)) {
				return false;
			}
		}
		return true;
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
