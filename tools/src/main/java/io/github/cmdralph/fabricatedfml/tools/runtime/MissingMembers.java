package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.mixin.Additions;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;

/**
 * Finds the public and protected members that the platform has in the game's classes and a launch doesn't: neither the
 * game's class with the recipes of the members and all hooks has one, nor a class above it, nor does a mixin of ours add it.
 * A mod that names such a member fails where it does.
 */
final class MissingMembers {
	private MissingMembers() {
	}

	/**
	 * @param library the runtime library's files
	 * @param patched the game as the platform has it, its nested classes called as the game's are
	 * @param game    the game's files
	 * @return the members as {@code class#name(args)ret} and {@code class#name:desc}
	 */
	static Set<String> find(Map<String, byte[]> library, Map<String, byte[]> patched, Map<String, byte[]> game) throws IOException {
		GamePatches patches = new GamePatches(library.keySet(), library::get, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		ClassBytesSource source = name -> {
			byte[] own = game.get(name + ".class");
			return own == null ? library.get(name + ".class") : patches.patch(name, own, hook -> true).bytes();
		};
		ClassIndex index = new ClassIndex(source, new ClassTweaks(), additions(library));
		Set<String> missing = new TreeSet<>();
		for (Map.Entry<String, byte[]> file : patched.entrySet()) {
			if (!file.getKey().endsWith(".class") || !game.containsKey(file.getKey())) continue;
			ClassNode theirs = MovedCalls.node(file.getValue());
			// Nobody else can name what a class without a name has.
			if (NestedClasses.isNumbered(theirs.name)) continue;
			for (MethodNode method : theirs.methods) {
				if (!isOpen(method.access) || method.name.equals("<clinit>")) continue;
				String key = method.name + method.desc;
				boolean there = method.name.equals("<init>") ? index.get(theirs.name).methods().containsKey(key)
						: index.resolveMethod(theirs.name, key) != ClassIndex.Resolution.MISSING;
				if (!there) missing.add(theirs.name + "#" + key);
			}
			for (FieldNode field : theirs.fields) {
				String key = field.name + ":" + field.desc;
				if (isOpen(field.access) && index.resolveField(theirs.name, key) == ClassIndex.Resolution.MISSING) missing.add(theirs.name + "#" + key);
			}
		}
		return missing;
	}

	private static boolean isOpen(int access) {
		return (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0 && (access & Opcodes.ACC_SYNTHETIC) == 0;
	}

	/** What the library's mixins add to each class of the game's. */
	private static Map<String, List<String>> additions(Map<String, byte[]> library) {
		Map<String, List<String>> additions = new LinkedHashMap<>();
		library.forEach((path, data) -> {
			if (!path.startsWith(LostCalls.OURS) || !path.endsWith(".class") || !path.contains("/mixin/")) return;
			String name = path.substring(0, path.length() - ".class".length());
			if (!ShippedMixins.isMixin(data)) return;
			Additions.of(name, data).forEach((type, more) -> additions.computeIfAbsent(type, key -> new ArrayList<>()).addAll(more));
		});
		return additions;
	}
}
