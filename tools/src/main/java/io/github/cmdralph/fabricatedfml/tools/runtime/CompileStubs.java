package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.AddedConstructors;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Writes the declarations of the game's classes with the members the platform adds to them, generated and by hand, for our
 * own code to compile against. They hold no code and never leave the build. Added members are public here whatever they really
 * are, because javac doesn't know that a mixin's code runs inside its target; the link check looks at the real ones.
 *
 * <p>Arguments: the output folder, the listing of the generated members, the folder of generated classes, then the class path the game's classes are on.
 */
public final class CompileStubs {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

	private CompileStubs() {
	}

	public static void main(String[] args) throws IOException, JsonException {
		Path out = Path.of(args[0]);
		Map<String, byte[]> generated = new TreeMap<>();
		Path root = Path.of(args[2]);
		try (Stream<Path> paths = Files.walk(root)) {
			for (Path path : paths.filter(one -> one.toString().endsWith(".class")).toList()) {
				generated.put(root.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
			}
		}
		Map<String, byte[]> game = Jars.read(Stream.of(args).skip(3).map(Path::of).filter(Files::isRegularFile).toList());
		Map<String, List<String>> byHand = ByHand.of(Json.parseObject(Files.readString(Path.of(args[1])), Integer.MAX_VALUE));
		for (Map.Entry<String, byte[]> stub : stubs(generated, byHand, game).entrySet()) {
			Path file = out.resolve(stub.getKey());
			Files.createDirectories(file.getParent());
			Files.write(file, stub.getValue());
		}
	}

	static Map<String, byte[]> stubs(Map<String, byte[]> generated, Map<String, List<String>> byHand, Map<String, byte[]> game) {
		Map<String, ClassNode> targets = new TreeMap<>();
		generated.values().forEach(data -> {
			ClassNode mixin = read(data);
			for (String target : targets(mixin)) add(targets.computeIfAbsent(target, name -> declared(game, name)), mixin);
		});
		game.keySet().forEach(path -> {
			if (!path.endsWith(".class")) return;
			String name = path.substring(0, path.length() - ".class".length());
			byte[] carrier = generated.get(AddedConstructors.carrier(name) + ".class");
			if (carrier != null) add(targets.computeIfAbsent(name, key -> declared(game, key)), read(carrier));
		});
		generated.forEach((path, data) -> {
			String name = path.substring(0, path.length() - ".class".length());
			int inner = name.lastIndexOf('$');
			if (!name.startsWith("net/minecraft/") || inner < 0) return;
			ClassNode outer = targets.computeIfAbsent(name.substring(0, inner), key -> declared(game, key));
			outer.innerClasses.add(new InnerClassNode(name, outer.name, name.substring(inner + 1), read(data).access & ~Opcodes.ACC_SUPER | Opcodes.ACC_STATIC));
		});
		byHand.forEach((target, members) -> declare(targets.computeIfAbsent(target, name -> declared(game, name)), members));
		Map<String, byte[]> stubs = new TreeMap<>();
		targets.forEach((name, node) -> {
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			stubs.put(name + ".class", writer.toByteArray());
		});
		// Classes that are new as a whole.
		generated.forEach((path, data) -> {
			if (path.startsWith("net/minecraft/")) stubs.put(path, data);
		});
		return stubs;
	}

	private static ClassNode read(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
		return node;
	}

	private static ClassNode declared(Map<String, byte[]> game, String name) {
		byte[] data = game.get(name + ".class");
		if (data == null) throw new IllegalStateException("The class path has no " + name);
		return read(data);
	}

	private static List<String> targets(ClassNode mixin) {
		if (mixin.invisibleAnnotations == null) return List.of();
		for (AnnotationNode annotation : mixin.invisibleAnnotations) {
			if (annotation.desc.equals(MIXIN) && annotation.values.get(1) instanceof List<?> list) {
				return list.stream().map(type -> ((Type) type).getInternalName()).toList();
			}
		}
		return List.of();
	}

	/** Adds the members with the mixin's own name read as the target's, as they are once merged. */
	private static void add(ClassNode target, ClassNode from) {
		ClassNode renamed = new ClassNode();
		from.accept(new ClassRemapper(renamed, new SimpleRemapper(Opcodes.ASM9, Map.of(from.name, target.name))));
		boolean carrier = targets(from).isEmpty();
		Set<String> present = new HashSet<>();
		target.fields.forEach(field -> present.add(field.name));
		target.methods.forEach(method -> present.add(method.name + method.desc));
		for (FieldNode field : renamed.fields) {
			if (!present.add(field.name)) continue;
			field.access = open(field.access);
			target.fields.add(field);
		}
		for (MethodNode method : renamed.methods) {
			boolean lambda = (method.access & Opcodes.ACC_SYNTHETIC) != 0 && (method.access & Opcodes.ACC_PRIVATE) != 0;
			if (lambda || method.name.startsWith("<") && !(carrier && method.name.equals("<init>")) || !present.add(method.name + method.desc)) continue;
			// Marked so for Mixin only; javac doesn't see synthetic members.
			method.access = open(method.access) & ~Opcodes.ACC_SYNTHETIC;
			target.methods.add(method);
		}
	}

	/** Members of which only the name and type are known. A class with a constructor among them can be extended, as writing it takes. */
	private static void declare(ClassNode target, List<String> members) {
		for (String member : members) {
			int desc = member.indexOf('(');
			if (desc < 0) {
				int colon = member.indexOf(':');
				target.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, member.substring(0, colon), member.substring(colon + 1), null, null));
				continue;
			}
			target.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, member.substring(0, desc), member.substring(desc), null, null));
			if (!member.startsWith("<init>")) continue;
			target.access &= ~Opcodes.ACC_FINAL;
			target.innerClasses.stream().filter(inner -> inner.name.equals(target.name)).forEach(inner -> inner.access &= ~Opcodes.ACC_FINAL);
			target.methods.stream().filter(method -> method.name.equals("<init>")).forEach(method -> method.access = open(method.access));
		}
	}

	private static int open(int access) {
		return access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC;
	}
}
