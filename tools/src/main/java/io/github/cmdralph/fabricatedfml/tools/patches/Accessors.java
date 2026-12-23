package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.tools.CanonicalCode;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;

/**
 * The methods a compiler numbers to let nested classes reach what they couldn't, {@code access$100}. A patch shifts the
 * numbers, so a call in patched code is given the name the game's method with the same code has; where the game has none,
 * the call is replaced by what the method does.
 */
final class Accessors {
	private static final Pattern NAME = Pattern.compile("access\\$\\d+");
	/** Behind a name that the game must not have, so that a call nothing stands for is found to be missing. */
	private static final String NONE = "$ffmlnone";

	private final Games games;
	private final String outer;
	private final Map<String, ClassNode> vanilla = new HashMap<>();
	private final Map<String, ClassNode> patched = new HashMap<>();

	Accessors(Games games, String outer) {
		this.games = games;
		this.outer = outer;
	}

	/** Renames or replaces the calls of accessors in a method of a patched class of the source file. */
	void apply(MethodNode method) {
		for (AbstractInsnNode insn : method.instructions.toArray()) {
			if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC || !NAME.matcher(call.name).matches()
					|| !NestedClasses.outer(call.owner).equals(outer) || !games.platform().vanilla.containsKey(call.owner + ".class")) {
				continue;
			}
			ClassNode after = patched.computeIfAbsent(call.owner, name -> Games.node(games.platform().patched.get(name + ".class"), 0));
			ClassNode before = vanilla.computeIfAbsent(call.owner, name -> Games.node(games.platform().vanilla.get(name + ".class"), 0));
			MethodNode wanted = find(after, call.name, call.desc);
			if (wanted == null) continue;
			List<String> code = CanonicalCode.of(after, wanted);
			MethodNode same = find(before, call.name, call.desc);
			if (same == null || !CanonicalCode.of(before, same).equals(code)) {
				same = before.methods.stream().filter(other -> NAME.matcher(other.name).matches() && other.desc.equals(call.desc)
						&& CanonicalCode.of(before, other).equals(code)).findFirst().orElse(null);
			}
			if (same != null) {
				call.name = same.name;
				continue;
			}
			List<AbstractInsnNode> body = body(wanted);
			if (body == null) {
				call.name += NONE;
				continue;
			}
			body.forEach(one -> method.instructions.insertBefore(call, one.clone(Map.of())));
			method.instructions.remove(call);
			method.maxStack += wanted.maxStack;
		}
	}

	private static MethodNode find(ClassNode owner, String name, String desc) {
		return owner.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(desc)).findFirst().orElse(null);
	}

	/**
	 * What an accessor does between loading its arguments and returning, when a caller can do the same: no variables, jumps
	 * or calls of a superclass. Null otherwise.
	 */
	private static List<AbstractInsnNode> body(MethodNode accessor) {
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : accessor.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		int at = 0;
		int slot = 0;
		for (Type argument : Type.getArgumentTypes(accessor.desc)) {
			if (at == code.size() || !(code.get(at) instanceof VarInsnNode load) || load.var != slot
					|| load.getOpcode() != argument.getOpcode(Opcodes.ILOAD)) {
				return null;
			}
			slot += argument.getSize();
			at++;
		}
		List<AbstractInsnNode> body = code.subList(at, code.size() - 1);
		boolean plain = body.stream().noneMatch(insn -> insn instanceof VarInsnNode || insn instanceof JumpInsnNode
				|| insn instanceof InvokeDynamicInsnNode || insn.getOpcode() == Opcodes.INVOKESPECIAL);
		return plain ? body : null;
	}
}
