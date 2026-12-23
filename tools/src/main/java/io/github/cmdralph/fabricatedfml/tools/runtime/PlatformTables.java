package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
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
 * it changes, the classes it unseals and the constructors it adds; {@code data/enums.json}, the enums it lets mods add
 * to; and in {@code classes/} the empty mixins that name the classes to reshape, with their config.
 *
 * <p>Arguments: the output folder, the listing of added members, the game's server jar, its patched jar, the platform's
 * jars separated by commas, then the game's jars.
 */
public final class PlatformTables {
	static final String CONFIG = "fabricated-fml.shapes.mixins.json";
	private static final String PACKAGE = "io/github/cmdralph/fabricatedfml/neoforge/shapes/";
	private static final String PLUGIN = "io.github.cmdralph.fabricatedfml.neoforge.ShapePlugin";
	/** The platform's package for extensible enums. */
	private static final String ENUMS = "net/neoforged/fml/common/asm/enumextension/";

	/**
	 * @param interfaces those of the classes that are interfaces
	 * @param unfit      the classes whose new superclass takes other constructor arguments, which stay as they are
	 */
	record Found(ClassShapes shapes, Set<String> interfaces, Set<String> unfit) {
	}

	private PlatformTables() {
	}

	public static void main(String[] args) throws IOException, JsonException {
		Path out = Path.of(args[0]);
		Map<String, byte[]> server = Jars.read(List.of(Path.of(args[2])));
		Map<String, byte[]> patched = Jars.read(List.of(Path.of(args[3])));
		ClassBytesSource platform = Jars.classes(Jars.read(Stream.of(args[4].split(",")).map(Path::of).toList()));
		Map<String, byte[]> game = Jars.read(Stream.of(args).skip(5).map(Path::of).toList());

		String listing = Files.readString(Path.of(args[1]));
		Found found = shapes(game, Jars.classes(patched).or(platform), listing);
		write(out.resolve("data/shapes.json"), found.shapes().write().getBytes(StandardCharsets.UTF_8));
		EnumTable enums = enums(game, Jars.classes(patched), listing);
		write(out.resolve("data/enums.json"), enums.write().getBytes(StandardCharsets.UTF_8));
		for (Map.Entry<String, byte[]> file : mixins(found, server.keySet()).entrySet()) write(out.resolve("classes").resolve(file.getKey()), file.getValue());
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

	static Found shapes(Map<String, byte[]> game, ClassBytesSource patched, String listing) throws JsonException {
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
		ClassShapes shapes = new ClassShapes(superclasses, unsealed, constructors(listing), nested(listing, patched));
		Set<String> interfaces = new TreeSet<>();
		for (String target : targets(shapes)) {
			ClassNode node = vanilla.readNode(target, ClassReader.SKIP_CODE);
			if (node != null && (node.access & Opcodes.ACC_INTERFACE) != 0) interfaces.add(target);
		}
		return new Found(shapes, interfaces, unfit);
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

	/** The classes the listing adds, by the outermost class each is written in. */
	static Map<String, List<String>> nested(String text, ClassBytesSource patched) throws JsonException {
		if (!(Json.parseObject(text, Integer.MAX_VALUE).get("added-classes") instanceof List<?> added)) throw new JsonException("The listing has no added classes");
		Map<String, List<String>> nested = new TreeMap<>();
		for (Object one : added) {
			if (!(one instanceof Map<?, ?> entry) || !(entry.get("class") instanceof String name)) throw new JsonException("An added class has no name");
			ClassNode node = patched.readNode(name, ClassReader.SKIP_CODE);
			if (node != null && node.nestHostClass != null) nested.computeIfAbsent(node.nestHostClass, host -> new ArrayList<>()).add(name);
		}
		return nested;
	}

	private static Set<String> targets(ClassShapes shapes) {
		Set<String> targets = new TreeSet<>(shapes.superclasses().keySet());
		targets.addAll(shapes.unsealed());
		targets.addAll(shapes.constructors().keySet());
		targets.addAll(shapes.nested().keySet());
		return targets;
	}

	/**
	 * One empty mixin for each class to reshape, and their config.
	 *
	 * @param server the files of the dedicated server's classes
	 */
	static Map<String, byte[]> mixins(Found found, Set<String> server) {
		Map<String, byte[]> files = new TreeMap<>();
		List<String> common = new ArrayList<>();
		List<String> client = new ArrayList<>();
		for (String target : targets(found.shapes())) {
			String simple = target.replace('/', '_').replace('$', '_');
			ClassNode mixin = new ClassNode();
			mixin.visit(Opcodes.V21, Opcodes.ACC_ABSTRACT | (found.interfaces().contains(target) ? Opcodes.ACC_INTERFACE : Opcodes.ACC_SUPER), PACKAGE + simple, null, "java/lang/Object", null);
			AnnotationNode annotation = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
			annotation.values = new ArrayList<>(List.of("value", List.of(Type.getObjectType(target))));
			mixin.invisibleAnnotations = new ArrayList<>(List.of(annotation));
			ClassWriter writer = new ClassWriter(0);
			mixin.accept(writer);
			files.put(PACKAGE + simple + ".class", writer.toByteArray());
			(server.contains(target + ".class") ? common : client).add(simple);
		}
		Map<String, Object> config = new LinkedHashMap<>();
		config.put("required", true);
		config.put("minVersion", "0.8.7");
		config.put("package", PACKAGE.substring(0, PACKAGE.length() - 1).replace('/', '.'));
		config.put("plugin", PLUGIN);
		config.put("compatibilityLevel", "JAVA_21");
		config.put("mixins", common);
		config.put("client", client);
		files.put(CONFIG, Json.write(config, true).getBytes(StandardCharsets.UTF_8));
		return files;
	}
}
