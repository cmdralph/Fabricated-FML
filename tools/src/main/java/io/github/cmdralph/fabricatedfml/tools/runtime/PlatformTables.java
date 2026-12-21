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
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Writes what the launcher must know about the platform's changes to the game: {@code data/shapes.json}, the superclasses
 * it changes and the classes it unseals; {@code data/additions.json}, the members it adds; and in {@code classes/} the
 * empty mixins that name the classes to reshape, with their config.
 *
 * <p>Arguments: the output folder, the listing of added members, the game's server jar, its patched jar, the platform's
 * jars separated by commas, then the game's jars.
 */
public final class PlatformTables {
	static final String CONFIG = "fabricated-fml.shapes.mixins.json";
	private static final String PACKAGE = "io/github/cmdralph/fabricatedfml/neoforge/shapes/";
	private static final String PLUGIN = "io.github.cmdralph.fabricatedfml.neoforge.ShapePlugin";

	/** @param unfit the classes whose new superclass takes other constructor arguments, which stay as they are */
	record Found(ClassShapes shapes, Set<String> unfit) {
	}

	private PlatformTables() {
	}

	public static void main(String[] args) throws IOException, JsonException {
		Path out = Path.of(args[0]);
		Map<String, byte[]> server = Jars.read(List.of(Path.of(args[2])));
		Map<String, byte[]> patched = Jars.read(List.of(Path.of(args[3])));
		ClassBytesSource platform = Jars.classes(Jars.read(Stream.of(args[4].split(",")).map(Path::of).toList()));
		Map<String, byte[]> game = Jars.read(Stream.of(args).skip(5).map(Path::of).toList());

		Found found = shapes(game, Jars.classes(patched).or(platform));
		write(out.resolve("data/shapes.json"), found.shapes().write().getBytes(StandardCharsets.UTF_8));
		String members = Files.readString(Path.of(args[1]));
		Map<String, List<String>> additions = additions(members);
		write(out.resolve("data/additions.json"), Json.write(new TreeMap<>(additions), true).getBytes(StandardCharsets.UTF_8));
		Set<String> constructed = new TreeSet<>();
		additions.forEach((target, added) -> {
			if (added.stream().anyMatch(member -> member.startsWith("<init>"))) constructed.add(target);
		});
		for (Map.Entry<String, byte[]> file : mixins(found.shapes(), constructed, server.keySet()).entrySet()) write(out.resolve("classes").resolve(file.getKey()), file.getValue());
		System.out.println("Shapes: " + found.shapes().superclasses().size() + " superclasses, " + found.shapes().unsealed().size() + " unsealed, not possible: "
				+ found.unfit());
	}

	private static void write(Path file, byte[] data) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent());
		Files.write(file, data);
	}

	static Found shapes(Map<String, byte[]> game, ClassBytesSource patched) {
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
		return new Found(new ClassShapes(superclasses, unsealed), unfit);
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

	/** The members by class, as {@code ClassIndex} takes them, from a listing that writes them {@code class#member}. */
	static Map<String, List<String>> additions(String listing) throws JsonException {
		Map<String, List<String>> additions = new LinkedHashMap<>();
		if (!(Json.parseObject(listing, Integer.MAX_VALUE).get("classes") instanceof List<?> classes)) throw new JsonException("The listing has no classes");
		for (Object one : classes) {
			if (!(one instanceof Map<?, ?> target)) throw new JsonException("A class of the listing is not an object");
			List<String> members = new ArrayList<>();
			for (String kind : List.of("constructors", "methods", "fields")) {
				if (!(target.get(kind) instanceof List<?> list)) throw new JsonException("A class of the listing has no " + kind);
				list.forEach(member -> members.add(String.valueOf(member).substring(String.valueOf(member).indexOf('#') + 1)));
			}
			additions.put(String.valueOf(target.get("target")), members);
		}
		return additions;
	}

	/**
	 * One empty mixin for each class to reshape, and their config.
	 *
	 * @param constructed the classes that get constructors
	 * @param server      the files of the dedicated server's classes
	 */
	static Map<String, byte[]> mixins(ClassShapes shapes, Set<String> constructed, Set<String> server) {
		Set<String> targets = new TreeSet<>(shapes.superclasses().keySet());
		targets.addAll(shapes.unsealed());
		targets.addAll(constructed);
		Map<String, byte[]> files = new TreeMap<>();
		List<String> common = new ArrayList<>();
		List<String> client = new ArrayList<>();
		for (String target : targets) {
			String simple = target.replace('/', '_').replace('$', '_');
			ClassNode mixin = new ClassNode();
			boolean isInterface = shapes.unsealed().contains(target) && !shapes.superclasses().containsKey(target) && !constructed.contains(target);
			mixin.visit(Opcodes.V21, Opcodes.ACC_ABSTRACT | (isInterface ? Opcodes.ACC_INTERFACE : Opcodes.ACC_SUPER), PACKAGE + simple, null, "java/lang/Object", null);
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
