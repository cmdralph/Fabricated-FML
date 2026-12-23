package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;

/**
 * The superclasses the platform changes and the classes it unseals, as they go into the game's classes. A superclass goes
 * in when the game's constructors can call the new one's as they are. Where the new one takes other arguments, it goes in
 * only when the hooks can put the platform's constructors in the place of all of the game's.
 *
 * @param table        what is applied to the game's classes
 * @param constructors by class, the constructors of the game's that have to be the platform's for it, as
 *                     {@code <init>(args)V}
 * @param unfit        the classes whose new superclass can't go in
 */
public record Shapes(ClassShapes table, Map<String, List<String>> constructors, Set<String> unfit) {
	/**
	 * @param game     the game's files
	 * @param platform the patched game and the platform's classes
	 * @param kept     whether a method, as {@code class#name(args)ret}, stays the game's
	 */
	public static Shapes of(Map<String, byte[]> game, ClassBytesSource platform, Predicate<String> kept) {
		Map<String, String> superclasses = new TreeMap<>();
		Set<String> unsealed = new TreeSet<>();
		Map<String, List<String>> constructors = new LinkedHashMap<>();
		Set<String> unfit = new TreeSet<>();
		ClassBytesSource vanilla = Jars.classes(game);
		for (String path : new TreeSet<>(game.keySet())) {
			// The platform's extra anonymous classes shift the numbers of the game's: the same name isn't the same class.
			if (!path.endsWith(".class") || path.matches(".*\\$\\d+\\.class")) continue;
			String name = path.substring(0, path.length() - ".class".length());
			ClassNode before = vanilla.readNode(name, ClassReader.SKIP_DEBUG);
			ClassNode after = platform.readNode(name, ClassReader.SKIP_DEBUG);
			if (before == null || after == null || before.superName == null) continue;
			if (before.permittedSubclasses != null && after.permittedSubclasses == null) unsealed.add(name);
			if (before.superName.equals(after.superName)) continue;
			ClassNode parent = platform.readNode(after.superName, ClassReader.SKIP_CODE);
			if (parent != null && fits(before, parent)) {
				superclasses.put(name, after.superName);
				continue;
			}
			List<String> replaced = parent == null ? null : replaced(before, after, kept);
			if (replaced == null) {
				unfit.add(name);
			} else {
				superclasses.put(name, after.superName);
				constructors.put(name, replaced);
			}
		}
		return new Shapes(new ClassShapes(superclasses, unsealed, Map.of(), Map.of()), constructors, unfit);
	}

	/** Whether every constructor's call of the superclass's finds the same one in the new superclass. */
	private static boolean fits(ClassNode node, ClassNode parent) {
		for (MethodNode method : node.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodInsnNode call = ClassShapes.superCall(method, node.superName);
			if (call != null && parent.methods.stream()
					.noneMatch(one -> one.name.equals("<init>") && one.desc.equals(call.desc) && (one.access & Opcodes.ACC_PRIVATE) == 0)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * The constructors of the game's that call a superclass's, in the game or on the platform, each of which the platform's
	 * of the same parameters takes the place of; null when one can't be replaced, as the class then keeps its superclass.
	 */
	private static List<String> replaced(ClassNode before, ClassNode after, Predicate<String> kept) {
		List<String> replaced = new ArrayList<>();
		for (MethodNode method : before.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodNode theirs = after.methods.stream().filter(one -> one.name.equals("<init>") && one.desc.equals(method.desc)).findFirst()
					.orElse(null);
			if (theirs == null) return null;
			MethodInsnNode handed = FieldValues.handsOverTo(before, method);
			MethodInsnNode hands = FieldValues.handsOverTo(after, theirs);
			// Both hand over to the same one of the game's, which is looked at itself.
			if (handed != null && hands != null && handed.desc.equals(hands.desc)) continue;
			String key = "<init>" + method.desc;
			if (kept.test(before.name + "#" + key)) return null;
			replaced.add(key);
		}
		return replaced;
	}
}
