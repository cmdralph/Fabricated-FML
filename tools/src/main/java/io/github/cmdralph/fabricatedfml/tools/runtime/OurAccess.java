package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Opens to our own code the added members it uses from outside their class. They have the access the platform gives them,
 * while our code is compiled against stubs that open them all, so javac can't say where that isn't enough. A mixin's code
 * counts as its target's, where it ends up.
 */
final class OurAccess {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

	/** The flags of the added members by class, each written {@code name(args)ret} or {@code name:desc}. */
	private final Map<String, Map<String, Integer>> added = new HashMap<>();
	private final ClassIndex classes;
	private final ClassTweaks open = new ClassTweaks();

	private OurAccess(ClassIndex classes) {
		this.classes = classes;
	}

	/**
	 * The class tweaker lines our classes need.
	 *
	 * @param listing the listing of the added members
	 * @param ours    our files, with the members' recipes
	 * @param game    the game's classes
	 */
	static List<String> lines(Map<String, Object> listing, Map<String, byte[]> ours, Map<String, byte[]> game) {
		OurAccess access = new OurAccess(new ClassIndex(Jars.classes(game).or(Jars.classes(ours))));
		access.read(listing, ours);
		ours.forEach((path, data) -> {
			// What is generated for the game's own packages is the platform's code, as its compiler has checked it.
			if (path.endsWith(".class") && !path.startsWith("net/minecraft/") && !path.startsWith("com/mojang/")) access.check(data);
		});
		return access.open.write("official").lines().skip(1).toList();
	}

	private void read(Map<String, Object> listing, Map<String, byte[]> ours) {
		Map<String, List<String>> members = ByHand.of(listing);
		for (Object one : (List<?>) listing.get("classes")) {
			Map<?, ?> generated = (Map<?, ?>) one;
			for (String kind : List.of("methods", "fields", "constructors")) {
				for (Object key : (List<?>) generated.get(kind)) {
					String[] member = String.valueOf(key).split("#", 2);
					members.computeIfAbsent(member[0], target -> new ArrayList<>()).add(member[1]);
				}
			}
		}
		members.forEach((target, names) -> {
			byte[] file = ours.get(ClassRecipes.MEMBERS + target + ClassRecipes.SUFFIX);
			if (file == null) return;
			ClassNode recipes = node(file, ClassReader.SKIP_CODE);
			Map<String, Integer> flags = new HashMap<>();
			recipes.methods.forEach(method -> flags.put(method.name + method.desc, method.access));
			recipes.fields.forEach(field -> flags.put(field.name + ":" + field.desc, field.access));
			flags.keySet().retainAll(names);
			added.put(target, flags);
		});
	}

	private void check(byte[] data) {
		ClassNode node = node(data, ClassReader.SKIP_DEBUG);
		List<String> from = OurMixins.isMixin(node) ? targets(node) : List.of(node.name);
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field) {
					boolean put = insn.getOpcode() == Opcodes.PUTFIELD || insn.getOpcode() == Opcodes.PUTSTATIC;
					use(node.name, from, method, field.owner, field.name + ":" + field.desc, put);
				} else if (insn instanceof MethodInsnNode call) {
					use(node.name, from, method, call.owner, call.name + call.desc, false);
				} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
					for (Object argument : dynamic.bsmArgs) {
						if (!(argument instanceof Handle handle)) continue;
						String member = handle.getName() + (handle.getDesc().startsWith("(") ? "" : ":") + handle.getDesc();
						use(node.name, from, method, handle.getOwner(), member, false);
					}
				}
			}
		}
	}

	/** Opens what one instruction of a method of ours uses, if that is an added member it can't reach. */
	private void use(String own, List<String> from, MethodNode method, String owner, String member, boolean put) {
		for (String here : from) {
			// A mixin names what it shadows as its own.
			String declarer = declarer(owner.equals(own) ? here : owner, member);
			if (declarer == null) continue;
			int access = added.get(declarer).get(member);
			int colon = member.indexOf(':');
			int split = colon < 0 ? member.indexOf('(') : colon;
			String name = member.substring(0, split);
			String desc = member.substring(colon < 0 ? split : split + 1);
			boolean reaches = (access & Opcodes.ACC_PUBLIC) != 0 || here.equals(declarer)
					|| (access & Opcodes.ACC_PRIVATE) == 0 && samePackage(here, declarer);
			if (!reaches && colon >= 0) {
				open.accessibleField(declarer, name, desc);
			} else if (!reaches) {
				open.accessibleMethod(declarer, name, desc);
				// Fabric makes a private method it opens final, and a mod's subclass with such a method must still load.
				if ((access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL)) == Opcodes.ACC_PRIVATE && !name.equals("<init>")) {
					open.extendableMethod(declarer, name, desc);
				}
			}
			boolean initialiser = here.equals(declarer) && (method.name.equals("<init>") || method.name.equals("<clinit>"));
			if (put && (access & Opcodes.ACC_FINAL) != 0 && !initialiser) open.mutableField(declarer, name, desc);
		}
	}

	/** The class that adds the member, looked for from the owner up; null when the owner's is another one. */
	private String declarer(String owner, String member) {
		if (added.getOrDefault(owner, Map.of()).containsKey(member)) return owner;
		ClassIndex.ClassInfo info = classes.get(owner);
		if (info == null) return null;
		if ((member.indexOf('(') >= 0 ? info.methods() : info.fields()).containsKey(member)) return null;
		List<String> above = new ArrayList<>(info.interfaces());
		if (info.superName() != null) above.add(0, info.superName());
		for (String type : above) {
			String found = declarer(type, member);
			if (found != null) return found;
		}
		return null;
	}

	private static List<String> targets(ClassNode mixin) {
		List<String> targets = new ArrayList<>();
		for (AnnotationNode annotation : mixin.invisibleAnnotations) {
			if (!annotation.desc.equals(MIXIN)) continue;
			for (int i = 1; i < annotation.values.size(); i += 2) {
				// The targets are classes under "value" or names under "targets"; the other entries are no lists.
				if (!(annotation.values.get(i) instanceof List<?> list)) continue;
				for (Object value : list) targets.add(value instanceof Type type ? type.getInternalName() : String.valueOf(value).replace('.', '/'));
			}
		}
		return targets;
	}

	private static boolean samePackage(String first, String second) {
		return first.substring(0, first.lastIndexOf('/') + 1).equals(second.substring(0, second.lastIndexOf('/') + 1));
	}

	private static ClassNode node(byte[] data, int options) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, options);
		return node;
	}
}
