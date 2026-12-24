package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

/**
 * The default methods of the platform's interfaces that a mixin of a Fabric mod hides, by adding a method of the same name
 * for its own use to a class that has the interface, or to a subclass.
 *
 * <p>The JVM doesn't look for a default method in the subclasses of a class with such a method, so calls of it fail there.
 * A class that has a method of its own for the interface's isn't affected, and Mixin then gives a unique one another name.
 */
final class HiddenDefaults {
	private HiddenDefaults() {
	}

	/** @return by the class that has the interface, each hidden method, as {@code name(args)ret}, with the interface */
	static Map<String, Map<String, String>> find(List<Installed> mods, ClassBytesSource game, ClassBytesSource others, GamePatches patches,
			boolean client) throws IOException {
		Map<String, Map<String, String>> hidden = new TreeMap<>();
		ClassTweaks tweaks = patches.tweaks();
		ClassIndex index = new ClassIndex(game.or(others));
		for (Installed mod : mods) {
			if (mod.mixinConfigs().isEmpty()) continue;
			MixinProbe probe = new MixinProbe(game, mod.mixinConfigs(), mod.onClassPath(), client, MixinProbe.WORK);
			for (String target : probe.targets()) {
				for (String method : probe.keeps(target)) look(target, method, index, tweaks, patches, hidden);
			}
		}
		return hidden;
	}

	private static void look(String target, String method, ClassIndex index, ClassTweaks tweaks, GamePatches patches,
			Map<String, Map<String, String>> hidden) throws IOException {
		Set<String> seen = new HashSet<>();
		for (String type = target; type != null && seen.add(type) && index.contains(type); type = index.get(type).superName()) {
			Integer own = index.get(type).methodAccess(method);
			// This is what is found for the interface's, in subclasses too.
			if (own != null && (own & Opcodes.ACC_PUBLIC) != 0 || patches.members(type).contains(method)) return;
			for (String direct : tweaks.interfacesOf(type)) {
				if (!hasDefault(direct, method, index)) continue;
				hidden.computeIfAbsent(type, key -> new TreeMap<>()).put(method, direct);
				return;
			}
		}
	}

	private static boolean hasDefault(String type, String method, ClassIndex index) {
		List<String> types = new ArrayList<>(List.of(type));
		for (int i = 0; i < types.size(); i++) {
			if (!index.contains(types.get(i))) continue;
			ClassIndex.ClassInfo info = index.get(types.get(i));
			Integer access = info.methodAccess(method);
			if (access != null) return (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0;
			for (String further : info.interfaces()) {
				if (!types.contains(further)) types.add(further);
			}
		}
		return false;
	}

	/** Gives a class methods of its own that call those of its interfaces. */
	static boolean cover(ClassNode node, Map<String, String> methods) {
		boolean changed = false;
		for (Map.Entry<String, String> method : methods.entrySet()) {
			int split = method.getKey().indexOf('(');
			String name = method.getKey().substring(0, split);
			String desc = method.getKey().substring(split);
			if (node.methods.stream().anyMatch(one -> one.name.equals(name) && one.desc.equals(desc))) continue;
			MethodNode own = new MethodNode(Opcodes.ACC_PUBLIC, name, desc, null, null);
			own.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
			int slot = 1;
			for (Type argument : Type.getArgumentTypes(desc)) {
				own.instructions.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
				slot += argument.getSize();
			}
			Type result = Type.getReturnType(desc);
			own.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, method.getValue(), name, desc, true));
			own.instructions.add(new InsnNode(result.getOpcode(Opcodes.IRETURN)));
			own.maxStack = Math.max(slot, result.getSize());
			own.maxLocals = slot;
			node.methods.add(own);
			changed = true;
		}
		return changed;
	}
}
