/*
 * Copyright (c) NeoForged and contributors
 * Adapted from FancyModLoader's RuntimeEnumExtender (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package io.github.cmdralph.fabricatedfml.core.enums;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.CodeSizeEvaluator;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Adds constants to an enum before its class is defined, with the code FML's {@code RuntimeEnumExtender} writes, so that
 * ordinals, arguments and what {@code getExtensionInfo} answers are the platform's. Ported from FancyModLoader (see
 * NOTICE); the constructors and parameters are checked beforehand, by {@link EnumChecks}.
 */
public final class EnumExtender {
	private static final String INFO_FIELD = "FML$ENUM_EXT_INFO";
	private static final int CONSTANT = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM;
	private static final int ARRAY = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;

	private final ClassNode node;
	private final Type type;
	private final Type proxy;
	private final Type info;
	private final Type check;
	private final Type extender;

	private EnumExtender(ClassNode node, String api) {
		this.node = node;
		type = Type.getObjectType(node.name);
		proxy = Type.getObjectType(api + "EnumProxy");
		info = Type.getObjectType(api + "ExtensionInfo");
		check = Type.getObjectType(api + "NetworkedEnum$NetworkCheck");
		extender = Type.getObjectType(api + "RuntimeEnumExtender");
	}

	/**
	 * Adds the constants, in the order given. {@code getExtensionInfo} is left to {@link #answer}.
	 *
	 * @param entries those of this enum, sorted
	 * @param about   what the platform says of the enum
	 * @param api     the internal name of the platform's enum extension package, with its slash
	 * @throws IllegalStateException when the class isn't written the way a compiler writes an enum
	 */
	public static void extend(ClassNode node, List<EnumEntry> entries, EnumInfo about, String api) {
		about.patch().apply(node);
		new EnumExtender(node, api).extend(entries, about);
	}

	/**
	 * The bytes of code that adding the constant puts into the enum's static initialiser, at most a few more. What goes
	 * into the method that makes the array of values is less for each constant, and so doesn't fill that first.
	 *
	 * @param about what the platform says of the enum, whose patch adds code of its own to some constants
	 */
	static int size(EnumEntry entry, EnumInfo about) {
		ClassNode node = new ClassNode();
		node.name = entry.target();
		EnumExtender extender = new EnumExtender(node, "");
		CodeSizeEvaluator size = new CodeSizeEvaluator(null);
		code(code -> {
			extender.create(code, entry, Short.MAX_VALUE, about);
			extender.give(code, entry);
		}).accept(size);
		// An ordinal may stand in for an argument, and takes up to two bytes more.
		return size.getMaxSize() + 2;
	}

	/** Makes {@code getExtensionInfo} answer what {@link #extend} noted. */
	public static void answer(ClassNode node, String api) {
		EnumExtender extender = new EnumExtender(node, api);
		MethodNode method = extender.method("getExtensionInfo", "()" + extender.info.getDescriptor());
		method.instructions.clear();
		method.tryCatchBlocks.clear();
		method.localVariables = null;
		method.visibleLocalVariableAnnotations = null;
		method.invisibleLocalVariableAnnotations = null;
		method.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, node.name, INFO_FIELD, extender.info.getDescriptor()));
		method.instructions.add(new InsnNode(Opcodes.ARETURN));
	}

	private void extend(List<EnumEntry> entries, EnumInfo about) {
		MethodNode clinit = method("<clinit>", "()V");
		MethodNode values = node.methods.stream().filter(method -> method.name.equals("$values")).findFirst().orElse(null);
		int vanilla = 0;
		int after = 0;
		Set<String> assigned = assigned(clinit);
		for (int i = 0; i < node.fields.size(); i++) {
			FieldNode field = node.fields.get(i);
			// Fabric Loader declares constants that a mixin would have to fill; they aren't among the values.
			if ((field.access & CONSTANT) != CONSTANT || !field.desc.equals(type.getDescriptor()) || !assigned.contains(field.name)) continue;
			vanilla++;
			after = i + 1;
		}
		node.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, INFO_FIELD, info.getDescriptor(), null, null));

		List<FieldNode> added = new ArrayList<>();
		for (EnumEntry entry : entries) added.add(new FieldNode(CONSTANT, entry.name(), type.getDescriptor(), null, null));
		int first = vanilla;
		InsnList create = code(code -> {
			for (int i = 0; i < entries.size(); i++) create(code, entries.get(i), first + i, about);
		});
		clinit.instructions.insertBefore(values != null ? valuesCall(clinit, values) : valuesCreation(clinit), create);

		InsnList tail = code(code -> {
			code.newInstance(info);
			code.dup();
			code.push(!entries.isEmpty());
			code.push(first);
			code.push(first + entries.size());
			if (about.network() != null) code.getStatic(check, about.network(), check);
			else code.push((String) null);
			code.invokeConstructor(info, new Method("<init>", Type.VOID_TYPE, new Type[] {Type.BOOLEAN_TYPE, Type.INT_TYPE, Type.INT_TYPE, check}));
			code.putStatic(type, INFO_FIELD, info);
			entries.forEach(entry -> give(code, entry));
		});
		clinit.instructions.insertBefore(last(clinit, Opcodes.RETURN), tail);
		node.fields.addAll(after, added);

		InsnList append = code(code -> append(code, added));
		if (values != null) values.instructions.insertBefore(last(values, Opcodes.ARETURN), append);
		else clinit.instructions.insertBefore(valuesStore(clinit), append);
	}

	/** A mod that keeps the proxy asks it for the constant. */
	private void give(GeneratorAdapter code, EnumEntry entry) {
		if (!(entry.params() instanceof EnumEntry.FromField source)) return;
		code.getStatic(Type.getObjectType(source.owner()), source.field(), proxy);
		code.getStatic(type, entry.name(), type);
		code.invokeVirtual(proxy, new Method("setValue", "(Ljava/lang/Enum;)V"));
	}

	/** {@code NAME = new E("NAME", ordinal, arguments...)} */
	private void create(GeneratorAdapter code, EnumEntry entry, int ordinal, EnumInfo about) {
		code.newInstance(type);
		code.dup();
		code.push(entry.name());
		code.push(ordinal);
		Type[] arguments = Type.getArgumentTypes(entry.constructor());
		for (int i = 0; i < arguments.length; i++) {
			if (i == about.indexed()) {
				code.push(ordinal);
				continue;
			}
			boolean isPath = i == about.named() && about.patch().pathNames();
			if (entry.params() instanceof EnumEntry.Values values) {
				Object value = values.values().get(i);
				push(code, isPath && value instanceof String name ? name.replace(':', '/') : value);
				continue;
			}
			if (entry.params() instanceof EnumEntry.FromField source) {
				code.getStatic(Type.getObjectType(source.owner()), source.field(), proxy);
				code.push(i);
				code.invokeVirtual(proxy, new Method("getParameter", "(I)Ljava/lang/Object;"));
			} else {
				EnumEntry.FromMethod source = (EnumEntry.FromMethod) entry.params();
				code.push(i);
				code.push(arguments[i]);
				code.invokeStatic(Type.getObjectType(source.owner()), new Method(source.method(), "(ILjava/lang/Class;)Ljava/lang/Object;"));
			}
			code.unbox(arguments[i]);
			if (i == about.named()) validate(code, entry.mod());
			if (isPath) {
				code.push((int) ':');
				code.push((int) '/');
				code.invokeVirtual(arguments[i], new Method("replace", "(CC)Ljava/lang/String;"));
			}
		}
		code.invokeConstructor(type, new Method("<init>", entry.descriptor()));
		code.putStatic(type, entry.name(), type);
	}

	/** A name a mod computes is checked as it is added, as FML does. */
	private void validate(GeneratorAdapter code, String mod) {
		code.push(mod);
		code.invokeStatic(extender, new Method("validateNameParameter", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"));
	}

	private static void push(GeneratorAdapter code, Object value) {
		if (value == null) code.push((String) null);
		else if (value instanceof String text) code.push(text);
		else if (value instanceof Character character) code.push((int) character);
		else if (value instanceof Boolean flag) code.push((boolean) flag);
		else if (value instanceof Long number) code.push((long) number);
		else if (value instanceof Float number) code.push((float) number);
		else if (value instanceof Double number) code.push((double) number);
		else code.push(((Number) value).intValue());
	}

	/** {@code values = Arrays.copyOf(values, values.length + n); values[NAME.ordinal()] = NAME;} on the array on the stack. */
	private void append(GeneratorAdapter code, List<FieldNode> added) {
		code.dup();
		code.arrayLength();
		code.push(added.size());
		code.math(GeneratorAdapter.ADD, Type.INT_TYPE);
		code.invokeStatic(Type.getObjectType("java/util/Arrays"), new Method("copyOf", "([Ljava/lang/Object;I)[Ljava/lang/Object;"));
		code.checkCast(Type.getType("[" + type.getDescriptor()));
		for (FieldNode field : added) {
			code.dup();
			code.getStatic(type, field.name, type);
			code.dup();
			code.invokeVirtual(type, new Method("ordinal", "()I"));
			code.swap();
			code.arrayStore(type);
		}
	}

	static InsnList code(Consumer<GeneratorAdapter> write) {
		MethodNode holder = new MethodNode(Opcodes.ASM9, Opcodes.ACC_STATIC, "code", "()V", null, null);
		write.accept(new GeneratorAdapter(holder, Opcodes.ACC_STATIC, "code", "()V"));
		return holder.instructions;
	}

	private MethodNode method(String name, String descriptor) {
		return node.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor)).findFirst()
				.orElseThrow(() -> missing(name + descriptor));
	}

	private IllegalStateException missing(String what) {
		return new IllegalStateException(node.name.replace('/', '.') + " has no " + what);
	}

	/** The fields the static initialiser fills. */
	private Set<String> assigned(MethodNode clinit) {
		Set<String> assigned = new HashSet<>();
		for (AbstractInsnNode one : clinit.instructions) {
			if (one.getOpcode() == Opcodes.PUTSTATIC && one instanceof FieldInsnNode field && field.owner.equals(node.name)) assigned.add(field.name);
		}
		return assigned;
	}

	/** Where javac's enums make the array of their values. */
	private AbstractInsnNode valuesCall(MethodNode clinit, MethodNode values) {
		for (AbstractInsnNode one : clinit.instructions) {
			if (one.getOpcode() == Opcodes.INVOKESTATIC && one instanceof MethodInsnNode call && call.owner.equals(node.name)
					&& call.name.equals(values.name) && call.desc.equals(values.desc)) return call;
		}
		throw missing("call of $values in its static initialiser");
	}

	/** Where ECJ's enums make it: the instruction that loads its length. */
	private AbstractInsnNode valuesCreation(MethodNode clinit) {
		for (AbstractInsnNode one : clinit.instructions) {
			if (one.getOpcode() == Opcodes.ANEWARRAY && one instanceof TypeInsnNode array && array.desc.equals(node.name)) return array.getPrevious();
		}
		throw missing("array of its values");
	}

	private AbstractInsnNode valuesStore(MethodNode clinit) {
		String descriptor = "[" + type.getDescriptor();
		FieldNode array = node.fields.stream().filter(field -> (field.access & ARRAY) == ARRAY && field.desc.equals(descriptor)).findFirst()
				.orElseThrow(() -> missing("field for its values"));
		for (AbstractInsnNode one : clinit.instructions) {
			if (one.getOpcode() == Opcodes.PUTSTATIC && one instanceof FieldInsnNode field && field.owner.equals(node.name)
					&& field.name.equals(array.name) && field.desc.equals(descriptor)) return field;
		}
		throw missing("assignment of its values");
	}

	private AbstractInsnNode last(MethodNode method, int opcode) {
		for (AbstractInsnNode one = method.instructions.getLast(); Objects.nonNull(one); one = one.getPrevious()) {
			if (one.getOpcode() == opcode) return one;
		}
		throw missing("end of " + method.name);
	}
}
