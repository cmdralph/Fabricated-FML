package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * Whether taken code can reach what it names from the class it ends up in. The platform's source patches make things of
 * the game wider than its access transformers say; for those the class tweaker gets lines of our own.
 */
public final class Access {
	/** The class code ends up in, with what gives it rights there: its name's package, its nest and the classes above. */
	public record From(String name, String nestHost, String superName) {
	}

	/** What has to be opened for the code that passed. */
	public final ClassTweaks open = new ClassTweaks();

	private final Platform platform;
	private final ClassIndex runtime;

	/** @param runtime the game after the change, with the members that are taken */
	public Access(Platform platform, ClassIndex runtime) {
		this.platform = platform;
		this.runtime = runtime;
	}

	/** Code that a mixin or a constructor's carrier puts into a class of the game. */
	public From target(String name) {
		ClassIndex.ClassInfo info = runtime.get(name);
		return new From(name, nestHost(name, info), info.superName());
	}

	/** An anonymous or local class of that code: Mixin moves it next to the target and into the target's nest. */
	From carried(ClassNode helper, String target) {
		return new From(helper.name, target(target).nestHost(), helper.superName);
	}

	/**
	 * A class that is copied as a whole. Only the listed added classes are made members of their nest host, so one written
	 * inside them counts as a nest of its own.
	 */
	From added(ClassNode node, boolean listed) {
		return new From(node.name, listed && node.nestHostClass != null ? node.nestHostClass : node.name, node.superName);
	}

	/** Why the class can't be loaded there, for what it extends and implements; null when it can. */
	public String refusal(From from, ClassNode header) {
		List<String> above = new ArrayList<>(header.interfaces);
		if (header.superName != null) above.add(header.superName);
		return above.stream().map(type -> type(from, type)).filter(Objects::nonNull).findFirst().orElse(null);
	}

	/**
	 * The first thing the code names that it can't be given, or null.
	 *
	 * @param carried the classes that go along with the code, as its instructions name them
	 */
	public String refusal(From from, List<MethodNode> code, Set<String> carried) {
		for (MethodNode method : code) {
			String why = references(from, method, carried);
			if (why == null) why = finalWrites(from, method, carried);
			if (why != null) return why;
		}
		return null;
	}

	private String references(From from, MethodNode method, Set<String> carried) {
		for (References.Reference reference : References.of(method)) {
			if (carried.contains(reference.owner())) continue;
			String why = type(from, reference.owner());
			if (why == null && reference.name() != null && !reference.owner().startsWith("[")) why = member(from, reference);
			if (why != null) return why;
		}
		return linked(method).stream().filter(type -> !carried.contains(type)).map(type -> type(from, type)).filter(Objects::nonNull)
				.findFirst().orElse(null);
	}

	/** The classes looked up besides those instructions name: what call sites and exception handlers are typed with. */
	private static List<String> linked(MethodNode method) {
		List<Type> types = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
			types.add(Type.getMethodType(dynamic.desc));
			for (Object argument : dynamic.bsmArgs) {
				if (argument instanceof Type type && type.getSort() == Type.METHOD) types.add(type);
			}
		}
		List<String> names = new ArrayList<>();
		for (Type type : types) {
			List<Type> parts = new ArrayList<>(List.of(type.getArgumentTypes()));
			parts.add(type.getReturnType());
			parts.stream().filter(part -> part.getSort() == Type.OBJECT || part.getSort() == Type.ARRAY)
					.forEach(part -> names.add(part.getInternalName()));
		}
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			if (block.type != null) names.add(block.type);
		}
		return names;
	}

	/** A class is reached when it is public or in the same package; nests don't count. */
	private String type(From from, String name) {
		if (name.startsWith("[")) {
			Type element = Type.getObjectType(name).getElementType();
			if (element.getSort() != Type.OBJECT) return null;
			name = element.getInternalName();
		}
		if (!platform.vanilla.containsKey(name + ".class")) return null;
		if ((runtime.get(name).access() & Opcodes.ACC_PUBLIC) != 0 || samePackage(from.name(), name)) return null;
		if (!PlatformTweaks.TWEAKABLE.test(name) || platform.patchedGame.get(name) == null) return name;
		open.accessibleClass(name);
		return null;
	}

	private String member(From from, References.Reference reference) {
		boolean method = reference.desc().startsWith("(");
		String member = reference.name() + (method ? "" : ":") + reference.desc();
		// A constructor is not inherited.
		String declarer = reference.name().equals("<init>") ? reference.owner() : Links.declarer(runtime, reference.owner(), member);
		if (declarer == null || !platform.vanilla.containsKey(declarer + ".class")) return null;
		ClassIndex.ClassInfo info = runtime.get(declarer);
		Integer access = access(info, member);
		// What a mixin adds is there as the platform wrote it.
		if (access == null || info.added().contains(member)) return null;
		Integer patched = access(platform.patchedGame.get(declarer), member);
		if (reaches(from, declarer, info, access, patched)) return null;
		if (patched == null || !PlatformTweaks.TWEAKABLE.test(declarer)) return declarer + "." + member;
		if (!method) {
			open.accessibleField(declarer, reference.name(), reference.desc());
			return null;
		}
		open.accessibleMethod(declarer, reference.name(), reference.desc());
		// Fabric makes a private method it opens final; the platform may leave it to be overridden.
		if ((access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == Opcodes.ACC_PRIVATE && (patched & Opcodes.ACC_FINAL) == 0
				&& (info.access() & Opcodes.ACC_INTERFACE) == 0 && !reference.name().equals("<init>")) {
			open.extendableMethod(declarer, reference.name(), reference.desc());
		}
		return null;
	}

	private boolean reaches(From from, String declarer, ClassIndex.ClassInfo info, int access, Integer patched) {
		if ((access & Opcodes.ACC_PUBLIC) != 0) return true;
		if ((access & Opcodes.ACC_PRIVATE) != 0) return from.name().equals(declarer) || from.nestHost().equals(nestHost(declarer, info));
		if (samePackage(from.name(), declarer)) return true;
		// The platform's compiler has checked each use of what it left protected. What it made public may be used in ways
		// protected doesn't allow, like on another object.
		return (access & Opcodes.ACC_PROTECTED) != 0 && patched != null && (patched & Opcodes.ACC_PROTECTED) != 0 && below(from, declarer);
	}

	private boolean below(From from, String declarer) {
		String name = from.superName();
		while (name != null && !name.equals(declarer)) {
			ClassIndex.ClassInfo info = runtime.get(name);
			name = info == null ? null : info.superName();
		}
		return name != null;
	}

	/** Only a class's own initialiser may set a final field, so any other writer needs it to stop being final. */
	private String finalWrites(From from, MethodNode method, Set<String> carried) {
		for (AbstractInsnNode insn : method.instructions) {
			boolean isStatic = insn.getOpcode() == Opcodes.PUTSTATIC;
			if (!isStatic && insn.getOpcode() != Opcodes.PUTFIELD) continue;
			FieldInsnNode put = (FieldInsnNode) insn;
			if (carried.contains(put.owner)) continue;
			String member = put.name + ":" + put.desc;
			String declarer = Links.declarer(runtime, put.owner, member);
			if (declarer == null || !platform.vanilla.containsKey(declarer + ".class")) continue;
			ClassIndex.ClassInfo info = runtime.get(declarer);
			if (info.added().contains(member) || (info.fieldAccess(member) & Opcodes.ACC_FINAL) == 0) continue;
			if (from.name().equals(declarer) && method.name.equals(isStatic ? "<clinit>" : "<init>")) continue;
			Integer patched = access(platform.patchedGame.get(declarer), member);
			if (patched == null || (patched & Opcodes.ACC_FINAL) != 0 || !PlatformTweaks.TWEAKABLE.test(declarer)) {
				return "a write to the final " + declarer + "." + member;
			}
			open.mutableField(declarer, put.name, put.desc);
		}
		return null;
	}

	/** The member's flags, or null when the class or the member isn't there. */
	private static Integer access(ClassIndex.ClassInfo info, String member) {
		if (info == null) return null;
		return member.indexOf('(') >= 0 ? info.methodAccess(member) : info.fieldAccess(member);
	}

	private static String nestHost(String name, ClassIndex.ClassInfo info) {
		return info.nestHost() == null ? name : info.nestHost();
	}

	private static boolean samePackage(String first, String second) {
		return first.substring(0, first.lastIndexOf('/') + 1).equals(second.substring(0, second.lastIndexOf('/') + 1));
	}
}
