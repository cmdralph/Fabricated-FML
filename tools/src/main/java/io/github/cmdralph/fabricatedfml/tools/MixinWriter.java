package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Writes the mixin that carries a class's taken members, in the way Fabric's Mixin copies them into the target:
 *
 * <ul>
 * <li>references to the target's own members stay the target's, as the code is copied unchanged;</li>
 * <li>references to the lambdas are the mixin's, because Mixin renames a mixin's private synthetic methods and only
 * follows its own name;</li>
 * <li>a public static member is marked synthetic, or Mixin refuses it;</li>
 * <li>an instance field the platform kept to its class or package is public and not final: our hand-written runtime code
 * reads it from outside the target, and nothing else can clash with a name the platform added;</li>
 * <li>anonymous classes and switch tables become the mixin's inner classes, which Mixin moves next to the target and
 * into its nest;</li>
 * <li>first values of fields go in a constructor, or the static initialiser, which Mixin merges into the target's;</li>
 * <li>values that need a constructor's parameters are set by a method injected at its end.</li>
 * </ul>
 */
final class MixinWriter {
	static final String PACKAGE = "io/github/cmdralph/fabricatedfml/neoforge/members/";
	private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

	private MixinWriter() {
	}

	/** The mixin's internal name: the target's in our package, nested names joined, as {@code $} means an inner class. */
	static String name(String target) {
		return PACKAGE + target.replace('$', '_') + "Members";
	}

	/** The mixin and its inner classes, by internal name. */
	static Map<String, byte[]> write(ClassMembers members) {
		ClassNode target = members.vanilla;
		boolean isInterface = (target.access & Opcodes.ACC_INTERFACE) != 0;
		String name = name(target.name);
		Map<String, String> helpers = new LinkedHashMap<>();
		for (String helper : members.helpers) helpers.put(helper, name + "$" + (helpers.size() + 1));

		ClassNode mixin = new ClassNode();
		boolean isAbstract = members.methods.stream().anyMatch(method -> (method.access & Opcodes.ACC_ABSTRACT) != 0);
		int classAccess = Opcodes.ACC_PUBLIC | (isInterface ? Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT
				: Opcodes.ACC_SUPER | (isAbstract ? Opcodes.ACC_ABSTRACT : 0));
		// Vanilla's superclass: Mixin wants one in the target's hierarchy, and calls to super stay as written.
		mixin.visit(members.patched.version, classAccess, name, null, isInterface ? "java/lang/Object" : target.superName, null);
		AnnotationNode annotation = new AnnotationNode(MIXIN);
		annotation.values = List.of("value", List.of(Type.getObjectType(target.name)));
		mixin.invisibleAnnotations = new ArrayList<>(List.of(annotation));
		helpers.values().forEach(helper -> mixin.innerClasses.add(new InnerClassNode(helper, null, null, Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC)));

		Set<FieldNode> setLater = new HashSet<>();
		members.afterwards.values().forEach(assigned -> assigned.values().forEach(entry -> setLater.add(entry.field())));
		for (FieldNode field : members.fields) {
			// Only a constructor may set a final field.
			int access = fieldAccess(field.access) & (setLater.contains(field) ? ~Opcodes.ACC_FINAL : -1);
			FieldNode copy = new FieldNode(access, field.name, field.desc, field.signature, field.value);
			copy.visibleAnnotations = field.visibleAnnotations;
			copy.invisibleAnnotations = field.invisibleAnnotations;
			mixin.fields.add(copy);
		}
		for (MethodNode method : members.methods) mixin.methods.add(copy(members, method, name, methodAccess(method.access, isInterface)));
		for (MethodNode lambda : members.lambdas) mixin.methods.add(copy(members, lambda, name, lambda.access));
		if (!members.values.isEmpty()) mixin.methods.add(copy(members, constructor(members, mixin.superName), name, Opcodes.ACC_PUBLIC));
		if (!members.staticValues.isEmpty()) mixin.methods.add(copy(members, staticInitialiser(members), name, Opcodes.ACC_STATIC));
		members.afterwards.forEach((desc, assigned) ->
				mixin.methods.add(copy(members, afterwards(members, desc, assigned.values(), "ffml$set" + mixin.methods.size()), name, Opcodes.ACC_PRIVATE)));

		Map<String, byte[]> classes = new LinkedHashMap<>();
		classes.put(name, write(mixin, helpers));
		helpers.forEach((original, renamed) -> classes.put(renamed, helper(members, original, helpers)));
		return classes;
	}

	private static int methodAccess(int access, boolean isInterface) {
		if ((access & Opcodes.ACC_PRIVATE) != 0) return access;
		if ((access & Opcodes.ACC_STATIC) != 0) return publicSynthetic(access);
		// Nothing compiled against the platform overrides it, and a vanilla subclass with the same method must still load.
		return isInterface ? access : access & ~Opcodes.ACC_FINAL;
	}

	private static int fieldAccess(int access) {
		if ((access & Opcodes.ACC_STATIC) != 0) return (access & Opcodes.ACC_PRIVATE) != 0 ? access : publicSynthetic(access);
		boolean hidden = (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0;
		return hidden ? access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL) | Opcodes.ACC_PUBLIC : access;
	}

	private static int publicSynthetic(int access) {
		return access & ~Opcodes.ACC_PROTECTED | Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC;
	}

	private static MethodNode copy(ClassMembers members, MethodNode method, String mixin, int access) {
		MethodNode copy = new MethodNode(access, method.name, method.desc, method.signature, method.exceptions.toArray(String[]::new));
		method.accept(copy);
		for (AbstractInsnNode insn : copy.instructions) {
			if (insn instanceof MethodInsnNode call && members.isLambda(call.owner, call.name, call.desc)) {
				call.owner = mixin;
			} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				Object[] arguments = dynamic.bsmArgs.clone();
				for (int i = 0; i < arguments.length; i++) {
					if (arguments[i] instanceof Handle handle && members.isLambda(handle.getOwner(), handle.getName(), handle.getDesc())) {
						arguments[i] = ClassMembers.redirect(handle, mixin);
					}
				}
				dynamic.bsmArgs = arguments;
			}
		}
		return copy;
	}

	/** A constructor whose lines other than the one of the {@code super} call are the initialiser Mixin takes. */
	private static MethodNode constructor(ClassMembers members, String superName) {
		MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		line(method, 1);
		method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		method.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false));
		int line = 2;
		for (Map.Entry<String, List<AbstractInsnNode>> value : members.values.entrySet()) {
			line(method, line++);
			method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
			store(members, method, value, Opcodes.PUTFIELD);
		}
		line(method, 1);
		method.instructions.add(new InsnNode(Opcodes.RETURN));
		method.maxStack = stack(members.values);
		method.maxLocals = 1;
		return method;
	}

	/** Its parameters are the constructor's, in the same places, and what Mixin adds. */
	private static MethodNode afterwards(ClassMembers members, String constructor, Collection<ClassMembers.Assigned> values, String name) {
		String desc = constructor.substring(0, constructor.indexOf(')')) + CALLBACK + ")V";
		MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE, name, desc, null, null);
		AnnotationNode at = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/At;");
		at.values = List.of("value", "TAIL");
		AnnotationNode inject = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/Inject;");
		inject.values = List.of("method", List.of("<init>" + constructor), "at", List.of(at));
		method.visibleAnnotations = new ArrayList<>(List.of(inject));
		for (ClassMembers.Assigned assigned : values) {
			method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
			assigned.value().forEach(insn -> method.instructions.add(insn.clone(Map.of())));
			method.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, members.vanilla.name, assigned.field().name, assigned.field().desc));
		}
		method.instructions.add(new InsnNode(Opcodes.RETURN));
		method.maxStack = stack(values.stream().mapToInt(assigned -> assigned.value().size()).max().orElse(0));
		method.maxLocals = Type.getArgumentsAndReturnSizes(desc) >> 2;
		return method;
	}

	private static MethodNode staticInitialiser(ClassMembers members) {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
		for (Map.Entry<String, List<AbstractInsnNode>> value : members.staticValues.entrySet()) {
			store(members, method, value, Opcodes.PUTSTATIC);
		}
		method.instructions.add(new InsnNode(Opcodes.RETURN));
		method.maxStack = stack(members.staticValues);
		return method;
	}

	/** A bound on the stack the values need: two slots for every instruction of the longest. */
	private static int stack(Map<String, List<AbstractInsnNode>> values) {
		return stack(values.values().stream().mapToInt(List::size).max().orElse(0));
	}

	static int stack(int instructions) {
		return 2 + 2 * instructions;
	}

	private static void line(MethodNode method, int line) {
		LabelNode label = new LabelNode();
		method.instructions.add(label);
		method.instructions.add(new LineNumberNode(line, label));
	}

	private static void store(ClassMembers members, MethodNode method, Map.Entry<String, List<AbstractInsnNode>> value, int opcode) {
		value.getValue().forEach(insn -> method.instructions.add(insn.clone(Map.of())));
		String desc = members.fields.stream().filter(field -> field.name.equals(value.getKey())).findFirst().orElseThrow().desc;
		method.instructions.add(new FieldInsnNode(opcode, members.vanilla.name, value.getKey(), desc));
	}

	private static byte[] helper(ClassMembers members, String original, Map<String, String> helpers) {
		ClassNode node = members.helper(original);
		if (NestedClasses.isSwitchMap(node)) {
			return SwitchMaps.only(node, helpers.get(original), members.switches.get(original));
		}
		ClassNode copy = new ClassNode();
		node.accept(copy);
		// Where it was made is now the mixin's business; its nest host stays, for Mixin to replace with the target's.
		copy.outerClass = null;
		copy.outerMethod = null;
		copy.outerMethodDesc = null;
		copy.innerClasses.removeIf(inner -> helpers.containsKey(inner.name));
		helpers.keySet().forEach(other -> copy.innerClasses.add(new InnerClassNode(other, null, null, Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC)));
		return write(copy, helpers);
	}

	static byte[] write(ClassNode node, Map<String, String> renames) {
		ClassWriter writer = new ClassWriter(0);
		ClassVisitor visitor = renames.isEmpty() ? writer : new ClassRemapper(writer, new SimpleRemapper(Opcodes.ASM9, renames));
		node.accept(visitor);
		return writer.toByteArray();
	}
}
