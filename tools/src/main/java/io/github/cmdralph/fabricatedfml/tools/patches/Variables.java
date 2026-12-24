package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/**
 * Gives methods of the platform's a variable of the game's back that they do without, where a mixin takes it by its name. It
 * is a copy of a parameter, made where the game makes it: before the instruction that follows there.
 */
final class Variables {
	private Variables() {
	}

	/** @param platform the patched class, whose methods the rules name get their variable */
	static void restore(ClassNode game, ClassNode platform, HookRules rules, boolean named) throws AnalyzerException {
		for (MethodNode method : platform.methods) {
			String key = platform.name + "#" + method.name + method.desc;
			String variable = rules.variable(key);
			if (variable == null) continue;
			MethodNode original = game.methods.stream().filter(one -> (one.name + one.desc).equals(method.name + method.desc)).findFirst()
					.orElseThrow(() -> new IllegalStateException("The game has no " + key));
			restore(original, method, variable, platform.name, named);
		}
	}

	private static void restore(MethodNode original, MethodNode method, String name, String owner, boolean named) throws AnalyzerException {
		String key = owner + "#" + method.name + method.desc;
		LocalVariableNode variable = original.localVariables == null ? null : original.localVariables.stream()
				.filter(one -> one.name.equals(name)).findFirst().orElse(null);
		if (variable == null) throw new IllegalStateException(key + " has no variable " + name + " in the game");
		Type type = Type.getType(variable.desc);
		List<AbstractInsnNode> then = Recipe.code(original);
		int next = 0;
		while (next < then.size() && original.instructions.indexOf(then.get(next)) < original.instructions.indexOf(variable.start)) next++;
		if (next < 2 || next == then.size() || !(then.get(next - 1) instanceof VarInsnNode store) || store.getOpcode() != type.getOpcode(Opcodes.ISTORE)
				|| store.var != variable.index || !(then.get(next - 2) instanceof VarInsnNode load) || load.getOpcode() != type.getOpcode(Opcodes.ILOAD)
				|| load.var >= parameters(method)) {
			throw new IllegalStateException("The variable " + name + " of " + key + " isn't a copy of a parameter");
		}

		// Lambdas are named anew by the compiler: any two are taken for the same.
		Alignment alignment = Alignment.of(original, handle -> "", method, handle -> "", named);
		List<AbstractInsnNode> now = Recipe.code(method);
		AbstractInsnNode place = null;
		for (int i = 0; i < now.size() && place == null; i++) {
			if (alignment.original[i] == next) place = now.get(i);
		}
		if (place == null) throw new IllegalStateException("The platform's " + key + " lacks what follows the variable " + name);
		int slot = method.maxLocals;
		method.maxLocals += type.getSize();
		method.maxStack = Math.max(method.maxStack, type.getSize());
		// The stack is empty where a statement starts, and after a label and its frame every way there comes by.
		method.instructions.insertBefore(place, new VarInsnNode(load.getOpcode(), load.var));
		method.instructions.insertBefore(place, new VarInsnNode(store.getOpcode(), slot));
		LabelNode start = new LabelNode();
		LabelNode end = new LabelNode();
		method.instructions.insertBefore(place, start);
		method.instructions.add(end);
		if (method.localVariables == null) method.localVariables = new ArrayList<>();
		method.localVariables.add(new LocalVariableNode(name, variable.desc, variable.signature, start, end, slot));
		tell(method, owner, slot, type);
	}

	/** The slots the object and the parameters take. */
	private static int parameters(MethodNode method) {
		return (Type.getArgumentsAndReturnSizes(method.desc) >> 2) - ((method.access & Opcodes.ACC_STATIC) != 0 ? 1 : 0);
	}

	/** Puts the variable into the frames of the places that can only be reached with it. */
	private static void tell(MethodNode method, String owner, int slot, Type type) throws AnalyzerException {
		Frame<BasicValue>[] frames = new Analyzer<>(new BasicInterpreter()).analyze(owner, method);
		Object kind = switch (type.getSort()) {
			case Type.LONG -> Opcodes.LONG;
			case Type.DOUBLE -> Opcodes.DOUBLE;
			case Type.FLOAT -> Opcodes.FLOAT;
			case Type.OBJECT, Type.ARRAY -> type.getInternalName();
			default -> Opcodes.INTEGER;
		};
		for (int i = 0; i < frames.length; i++) {
			if (!(method.instructions.get(i) instanceof FrameNode frame) || frames[i] == null
					|| frames[i].getLocal(slot) == BasicValue.UNINITIALIZED_VALUE) {
				continue;
			}
			List<Object> locals = frame.local == null ? new ArrayList<>() : new ArrayList<>(frame.local);
			int size = locals.stream().mapToInt(local -> local == Opcodes.LONG || local == Opcodes.DOUBLE ? 2 : 1).sum();
			for (; size < slot; size++) locals.add(Opcodes.TOP);
			locals.add(kind);
			frame.local = locals;
		}
	}
}
