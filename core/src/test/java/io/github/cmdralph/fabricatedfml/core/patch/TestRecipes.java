package io.github.cmdralph.fabricatedfml.core.patch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Writes recipe files for tests from a class as the game has it and as the platform does. */
final class TestRecipes {
	private TestRecipes() {
	}

	static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	static byte[] bytes(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}

	/** A file that changes or adds these methods, each to the platform's, and adds these fields. */
	static byte[] file(byte[] game, byte[] platform, List<String> methods, String... fields) {
		ClassNode before = node(game);
		ClassNode after = node(platform);
		Map<String, MethodNode> old = before.methods.stream().collect(Collectors.toMap(method -> method.name + method.desc, method -> method));
		List<MethodNode> recipes = new ArrayList<>();
		for (String key : methods) {
			MethodNode method = after.methods.stream().filter(one -> key.equals(one.name + one.desc)).findFirst().orElseThrow();
			recipes.add(old.containsKey(key) ? recipe(key, old.get(key), method) : method);
		}
		List<FieldNode> added = after.fields.stream().filter(field -> List.of(fields).contains(field.name)).toList();
		return ClassRecipes.write(before, recipes, added);
	}

	/** The platform's method with copies of the game's instructions where it has them, by the longest common subsequence. */
	private static MethodNode recipe(String key, MethodNode game, MethodNode platform) {
		List<AbstractInsnNode> old = Recipe.code(game);
		List<AbstractInsnNode> code = Recipe.code(platform);
		int[][] common = new int[old.size() + 1][code.size() + 1];
		for (int i = old.size() - 1; i >= 0; i--) {
			for (int j = code.size() - 1; j >= 0; j--) {
				common[i][j] = same(old.get(i), code.get(j)) ? common[i + 1][j + 1] + 1 : Math.max(common[i + 1][j], common[i][j + 1]);
			}
		}
		Map<AbstractInsnNode, Integer> copied = new HashMap<>();
		for (int i = 0, j = 0; i < old.size() && j < code.size();) {
			if (same(old.get(i), code.get(j))) copied.put(code.get(j++), i++);
			else if (common[i + 1][j] >= common[i][j + 1]) i++;
			else j++;
		}
		MethodNode recipe = new MethodNode(platform.access, platform.name, platform.desc, null, null);
		recipe.maxStack = platform.maxStack;
		recipe.maxLocals = platform.maxLocals;
		recipe.localVariables = platform.localVariables;
		Map<LabelNode, LabelNode> labels = new HashMap<>();
		for (AbstractInsnNode insn : platform.instructions) {
			if (insn instanceof LabelNode label) labels.put(label, label);
		}
		int from = -1;
		int to = -1;
		for (AbstractInsnNode insn : platform.instructions.toArray()) {
			Integer at = copied.get(insn);
			if (at != null && at == to) {
				to++;
				continue;
			}
			if (from >= 0 && insn.getOpcode() >= 0) {
				recipe.instructions.add(Recipe.copy(key, from, to));
				from = -1;
				to = -1;
			}
			if (at != null) {
				from = at;
				to = at + 1;
			} else if (insn.getOpcode() >= 0 || from < 0) {
				recipe.instructions.add(insn.clone(labels));
			} else if (insn instanceof LabelNode) {
				recipe.instructions.add(Recipe.copy(key, from, to));
				from = -1;
				to = -1;
				recipe.instructions.add(insn);
			}
		}
		if (from >= 0) recipe.instructions.add(Recipe.copy(key, from, to));
		return recipe;
	}

	private static boolean same(AbstractInsnNode a, AbstractInsnNode b) {
		if (a.getOpcode() != b.getOpcode() || a instanceof JumpInsnNode) return false;
		if (a instanceof VarInsnNode var) return var.var == ((VarInsnNode) b).var;
		if (a instanceof IntInsnNode value) return value.operand == ((IntInsnNode) b).operand;
		if (a instanceof LdcInsnNode constant) return constant.cst.equals(((LdcInsnNode) b).cst);
		if (a instanceof MethodInsnNode call) {
			MethodInsnNode other = (MethodInsnNode) b;
			return call.owner.equals(other.owner) && call.name.equals(other.name) && call.desc.equals(other.desc);
		}
		if (a instanceof FieldInsnNode field) {
			FieldInsnNode other = (FieldInsnNode) b;
			return field.owner.equals(other.owner) && field.name.equals(other.name) && field.desc.equals(other.desc);
		}
		return a.getOpcode() != Opcodes.INVOKEDYNAMIC;
	}
}
