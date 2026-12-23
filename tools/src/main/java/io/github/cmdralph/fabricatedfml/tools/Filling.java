package io.github.cmdralph.fabricatedfml.tools;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Which of the game's methods give an added field its value once they are the platform's: what is left for a field whose
 * value can't be put into the game's methods by itself. A hook for such a method is the platform's whole method.
 *
 * @param methods  as {@code class#name(args)ret}; none for a field that nothing the game has sets
 * @param obstacle why the game's methods can't give the value that way, or null
 */
record Filling(List<String> methods, String obstacle) {
	private static final String CLINIT = "<clinit>()V";

	/**
	 * For a static field, the static initialiser. For one of an object, the game's constructors that don't hand over to
	 * another one, or that the platform's form sets it in; and where the platform takes other parameters in a constructor's
	 * place, the game's methods that call the game's one, which have to call the platform's.
	 *
	 * @param platform what the game's classes and the patched ones are looked up in
	 */
	static Filling of(Platform platform, ClassNode game, ClassNode patched, FieldNode field) {
		if ((field.access & Opcodes.ACC_STATIC) != 0) {
			MethodNode initialiser = method(patched, "<clinit>", "()V");
			return new Filling(initialiser != null && stores(patched, initialiser, field) ? List.of(patched.name + "#" + CLINIT) : List.of(), null);
		}
		boolean set = patched.methods.stream().anyMatch(method -> method.name.equals("<init>") && stores(patched, method, field));
		Set<String> methods = new TreeSet<>();
		for (MethodNode constructor : game.methods) {
			if (!constructor.name.equals("<init>")) continue;
			MethodInsnNode handed = FieldValues.handsOverTo(game, constructor);
			MethodNode theirs = method(patched, "<init>", constructor.desc);
			if (theirs == null) {
				if (handed != null || !set) continue;
				Set<String> callers = Callers.of(platform.vanilla, game.name, constructor.desc);
				if (callers.isEmpty()) {
					return new Filling(List.of(), "the platform has no constructor in the place of the game's <init>" + constructor.desc
							+ ", and nothing in the game calls that one");
				}
				for (String caller : callers) {
					if (!has(platform, caller)) {
						return new Filling(List.of(), "the platform has nothing in the place of " + caller + ", which makes objects without it");
					}
					methods.add(caller);
				}
				continue;
			}
			MethodInsnNode hands = FieldValues.handsOverTo(patched, theirs);
			// One that hands over as the game's does, and sets nothing itself, stays as it is: the other one is looked at.
			boolean passed = handed != null && hands != null && handed.desc.equals(hands.desc);
			if (stores(patched, theirs, field) || !passed && reaches(patched, theirs, field)) methods.add(patched.name + "#<init>" + constructor.desc);
		}
		return new Filling(List.copyOf(methods), null);
	}

	/** Whether the patched game has the method, given as {@code class#name(args)ret}. */
	private static boolean has(Platform platform, String method) {
		int hash = method.indexOf('#');
		byte[] patched = platform.patched.get(method.substring(0, hash) + ".class");
		return patched != null && NestedClasses.node(patched, ClassReader.SKIP_CODE).methods.stream()
				.anyMatch(one -> (one.name + one.desc).equals(method.substring(hash + 1)));
	}

	/** Whether the constructor sets the field, itself or in one it hands over to. */
	private static boolean reaches(ClassNode owner, MethodNode constructor, FieldNode field) {
		for (MethodNode next = constructor; next != null;) {
			if (stores(owner, next, field)) return true;
			MethodInsnNode call = FieldValues.handsOverTo(owner, next);
			next = call == null ? null : method(owner, "<init>", call.desc);
		}
		return false;
	}

	private static boolean stores(ClassNode owner, MethodNode method, FieldNode field) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode put && (put.getOpcode() == Opcodes.PUTFIELD || put.getOpcode() == Opcodes.PUTSTATIC)
					&& put.owner.equals(owner.name) && put.name.equals(field.name) && put.desc.equals(field.desc)) {
				return true;
			}
		}
		return false;
	}

	private static MethodNode method(ClassNode owner, String name, String desc) {
		return owner.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(desc)).findFirst().orElse(null);
	}
}
