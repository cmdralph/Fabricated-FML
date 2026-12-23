package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Has methods of the platform's make the game's call again that they replace by one with more arguments, where a mixin of
 * a Fabric mod's needs the one and those of the platform's mods need the other. A static method makes one result of the two.
 */
final class BothCalls {
	private BothCalls() {
	}

	/** @param platform the patched class, whose methods the rules name get the second call */
	static void restore(ClassNode game, ClassNode platform, HookRules rules) {
		for (MethodNode method : platform.methods) {
			String key = platform.name + "#" + method.name + method.desc;
			HookRules.Both both = rules.both(key);
			if (both == null) continue;
			MethodNode original = game.methods.stream().filter(one -> (one.name + one.desc).equals(method.name + method.desc)).findFirst()
					.orElseThrow(() -> new IllegalStateException("The game has no " + key));
			List<MethodInsnNode> theirs = calls(method).filter(call -> name(call).equals(both.call())).toList();
			if (theirs.isEmpty()) throw new IllegalStateException("The platform's " + key + " doesn't call " + both.call());
			MethodInsnNode replaced = replaced(original, theirs.get(0), key);
			for (MethodInsnNode call : theirs) restore(method, call, replaced, both.joiner());
		}
	}

	private static Stream<MethodInsnNode> calls(MethodNode method) {
		return Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast);
	}

	private static String name(MethodInsnNode call) {
		return call.owner + "." + call.name + call.desc;
	}

	/** The game's call of the same name that takes only the first of the arguments. */
	private static MethodInsnNode replaced(MethodNode original, MethodInsnNode call, String key) {
		List<Type> arguments = List.of(Type.getArgumentTypes(call.desc));
		List<MethodInsnNode> found = calls(original).filter(one -> one.owner.equals(call.owner) && one.name.equals(call.name)
				&& one.getOpcode() == call.getOpcode() && Type.getReturnType(one.desc).equals(Type.getReturnType(call.desc))).filter(one -> {
					List<Type> some = List.of(Type.getArgumentTypes(one.desc));
					return some.size() < arguments.size() && some.equals(arguments.subList(0, some.size()));
				}).toList();
		if (found.stream().map(one -> one.desc).distinct().count() != 1) {
			throw new IllegalStateException("The game's " + key + " has no one call that " + name(call) + " replaces");
		}
		return found.get(0);
	}

	/** The arguments go to slots of their own, from which each call gets what it takes. */
	private static void restore(MethodNode method, MethodInsnNode call, MethodInsnNode replaced, String joiner) {
		Type[] arguments = Type.getArgumentTypes(call.desc);
		Type[] taken = call.getOpcode() == Opcodes.INVOKESTATIC ? arguments
				: Stream.concat(Stream.of(Type.getObjectType(call.owner)), Arrays.stream(arguments)).toArray(Type[]::new);
		int[] slots = new int[taken.length];
		for (int i = 0; i < taken.length; i++) {
			slots[i] = method.maxLocals;
			method.maxLocals += taken[i].getSize();
		}
		InsnList before = new InsnList();
		for (int i = taken.length - 1; i >= 0; i--) before.add(new VarInsnNode(taken[i].getOpcode(Opcodes.ISTORE), slots[i]));
		load(before, taken, slots, taken.length - arguments.length + Type.getArgumentTypes(replaced.desc).length);
		before.add(new MethodInsnNode(replaced.getOpcode(), replaced.owner, replaced.name, replaced.desc, replaced.itf));
		load(before, taken, slots, taken.length);
		method.instructions.insertBefore(call, before);
		Type result = Type.getReturnType(call.desc);
		int name = joiner.indexOf('.');
		method.instructions.insert(call, new MethodInsnNode(Opcodes.INVOKESTATIC, joiner.substring(0, name), joiner.substring(name + 1),
				Type.getMethodDescriptor(result, result, result), false));
		method.maxStack += 2 * result.getSize();
	}

	private static void load(InsnList code, Type[] types, int[] slots, int count) {
		for (int i = 0; i < count; i++) code.add(new VarInsnNode(types[i].getOpcode(Opcodes.ILOAD), slots[i]));
	}
}
