package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InnerClassNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.tools.PlatformKind;

/**
 * Gives stubs what the class tweaker and the table of class shapes change in the game's classes, for a build whose compiler
 * sees a game that nothing has changed: Loom applies neither to a game it has in other names than the tweaker's.
 */
final class Reshaped {
	private final ClassTweaks tweaks;
	private final ClassShapes shapes;
	private final Set<String> named = new TreeSet<>();
	private final Map<String, byte[]> patched;
	private final Map<String, byte[]> platform;

	/**
	 * @param tweaker  the text of the class tweaker
	 * @param patched  the patched game's files, whose signatures say what a class's new supertypes are given
	 * @param platform the files of the platform's jars
	 */
	Reshaped(String tweaker, ClassShapes shapes, Map<String, byte[]> patched, Map<String, byte[]> platform) {
		this.tweaks = ClassTweaks.read(tweaker);
		this.shapes = shapes;
		this.patched = patched;
		this.platform = platform;
		tweaker.lines().skip(1).map(line -> line.split("\t")).filter(words -> words.length > 2)
				.forEach(words -> named.add(words[0].equals("inject-interface") ? words[1] : words[2]));
		named.addAll(shapes.superclasses().keySet());
		named.addAll(shapes.unsealed());
		named.addAll(shapes.nested().keySet());
	}

	/**
	 * The classes of the game that need a stub for this: those that are changed and, as a compiler reads a nested class's
	 * access from the one around it too, those around them.
	 *
	 * @param generated the classes that are new as a whole, which are what they are
	 */
	Set<String> targets(Map<String, byte[]> game, Map<String, byte[]> generated) {
		Set<String> targets = new TreeSet<>();
		for (String name : named) {
			if (generated.containsKey(name + ".class")) continue;
			if (!game.containsKey(name + ".class")) throw new IllegalStateException("The class path has no " + name);
			targets.add(name);
			for (int end = name.lastIndexOf('$'); end > 0; end = name.lastIndexOf('$', end - 1)) {
				if (game.containsKey(name.substring(0, end) + ".class")) targets.add(name.substring(0, end));
			}
		}
		return targets;
	}

	/** Changes the declarations of a class. */
	void apply(ClassNode node) {
		String own = node.signature;
		String superName = node.superName;
		List<String> interfaces = List.copyOf(node.interfaces);

		shapes.apply(node);
		for (String added : tweaks.interfacesOf(node.name)) {
			if (!node.interfaces.contains(added)) node.interfaces.add(added);
		}
		node.signature = superName.equals(node.superName) && interfaces.equals(node.interfaces) ? own : signature(node, own);

		node.access = tweaks.classAccess(node.name, node.access);
		for (InnerClassNode inner : node.innerClasses) inner.access = tweaks.classAccess(inner.name, inner.access);
		node.fields.forEach(field -> field.access = tweaks.fieldAccess(node.name, field.name, field.desc, field.access));
		node.methods.forEach(method -> method.access = tweaks.methodAccess(node.name, method.name, method.desc, method.access));
	}

	/**
	 * A compiler takes a class's supertypes from its signature where it has one, so the new ones have to be in it: with the
	 * type arguments the patched game gives them.
	 */
	private String signature(ClassNode node, String own) {
		byte[] data = patched.get(node.name + ".class");
		String theirs = data == null ? null : read(data).signature;
		if (own == null && theirs == null) return null;
		List<String> before = own == null ? List.of("") : ClassSignature.parts(own);
		List<String> after = theirs == null ? List.of("") : ClassSignature.parts(theirs);
		StringBuilder signature = new StringBuilder(theirs != null ? after.get(0) : before.get(0));
		List<String> supertypes = new ArrayList<>(List.of(node.superName));
		supertypes.addAll(node.interfaces);
		for (String type : supertypes) {
			String written = ClassSignature.of(after, type);
			if (written == null) written = ClassSignature.of(before, type);
			signature.append(written != null ? written : "L" + type + ";");
		}
		return signature.toString();
	}

	/**
	 * Declarations of the platform's classes that the stubs have as supertypes and that the class path lacks, with theirs.
	 *
	 * @param game  the class path's files
	 * @param stubs the stubs so far, to which these are added
	 */
	void addPlatform(Map<String, byte[]> game, Map<String, byte[]> stubs) {
		List<String> waiting = new ArrayList<>();
		stubs.values().forEach(data -> waiting.addAll(supertypes(read(data))));
		while (!waiting.isEmpty()) {
			String name = waiting.remove(waiting.size() - 1);
			String path = name + ".class";
			if (!name.startsWith(PlatformKind.FORGE_CODE) || stubs.containsKey(path) || game.containsKey(path)) continue;
			byte[] data = platform.get(path);
			if (data == null) throw new IllegalStateException("Neither the class path nor the platform's jars have " + name);
			ClassNode node = read(data);
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			stubs.put(path, writer.toByteArray());
			waiting.addAll(supertypes(node));
		}
	}

	private static List<String> supertypes(ClassNode node) {
		List<String> types = new ArrayList<>(node.interfaces);
		if (node.superName != null) types.add(node.superName);
		return types;
	}

	private static ClassNode read(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
		return node;
	}
}
