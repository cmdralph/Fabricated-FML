package io.github.cmdralph.fabricatedfml.core.link;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;

/** The references one method's code makes. */
final class CodeChecks {
	private static final String LAMBDAS = "java/lang/invoke/LambdaMetafactory";
	/** Dynamic constants take dynamic constants; a hostile class may nest them without end. */
	private static final int MAX_NESTING = 8;

	private final MemberResolver resolver;
	private final Hierarchy self;
	private final String name;
	private final int version;
	private final String method;
	private final String in;
	private final Set<LinkProblem> out;

	/**
	 * @param self    the hierarchy of the class whose code this is
	 * @param version the class file's version
	 */
	CodeChecks(MemberResolver resolver, Hierarchy self, int version, String method, String descriptor, Set<LinkProblem> out) {
		this.resolver = resolver;
		this.self = self;
		this.name = self.chain().get(0).name();
		this.version = version & 0xffff;
		this.method = method;
		this.in = name + "." + method + descriptor;
		this.out = out;
	}

	/** What executing an instruction resolves. */
	void instruction(AbstractInsnNode instruction) {
		if (instruction instanceof MethodInsnNode call) {
			invoke(call.getOpcode(), call.owner, call.name, call.desc, call.itf);
		} else if (instruction instanceof FieldInsnNode access) {
			int opcode = access.getOpcode();
			field(access.owner, access.name, access.desc, opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC,
					opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC, false);
		} else if (instruction instanceof TypeInsnNode type) {
			if (classRef(type.desc) && type.getOpcode() == Opcodes.NEW) instantiable(type.desc);
		} else if (instruction instanceof MultiANewArrayInsnNode array) {
			classRef(array.desc);
		} else if (instruction instanceof LdcInsnNode load) {
			constant(load.cst, 0);
		} else if (instruction instanceof InvokeDynamicInsnNode dynamic) {
			descriptor(dynamic.desc);
			handle(dynamic.bsm);
			for (Object argument : dynamic.bsmArgs) constant(argument, 0);
		}
	}

	/** Whether the class (or an array's element class) is there and may be used. */
	boolean classRef(String reference) {
		String element = Descriptors.elementClass(reference);
		if (element == null) return true;
		ClassInfo info = resolver.info(element);
		if (info == null) {
			report(LinkProblem.Kind.MISSING_CLASS, element, null);
			return false;
		}
		if (MemberResolver.classAccessible(name, element, info)) return true;
		report(LinkProblem.Kind.NOT_ACCESSIBLE, element, null);
		return false;
	}

	private void report(LinkProblem.Kind kind, String owner, String member) {
		out.add(new LinkProblem(kind, in, owner, member));
	}

	/** The classes of a method type or a method handle's type are resolved, unlike those of a plain member reference. */
	private void descriptor(String descriptor) {
		for (String each : Descriptors.classes(descriptor)) classRef(each);
	}

	private void instantiable(String type) {
		ClassInfo info = resolver.info(type);
		if (info != null && (info.access() & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) != 0) {
			report(LinkProblem.Kind.INCOMPATIBLE_CLASS, type, null);
		}
	}

	private MemberResolver.Found found(MemberResolver.Lookup lookup, LinkProblem.Kind kind, String owner, String member) {
		if (lookup.found() != null) return lookup.found();
		if (lookup.missingSupertype() != null) report(LinkProblem.Kind.MISSING_SUPERTYPE, lookup.missingSupertype(), null);
		else if (!lookup.isUnknown()) report(kind, owner, member);
		return null;
	}

	private void field(String owner, String field, String descriptor, boolean isStatic, boolean write, boolean viaHandle) {
		if (!classRef(owner)) return;
		String member = field + ":" + descriptor;
		if (owner.startsWith("[")) {
			report(LinkProblem.Kind.MISSING_FIELD, owner, member);
			return;
		}
		MemberResolver.Found found = found(resolver.field(owner, member), LinkProblem.Kind.MISSING_FIELD, owner, member);
		if (found == null) return;
		if (!resolver.accessible(self, owner, found)) {
			report(LinkProblem.Kind.NOT_ACCESSIBLE, found.declaring(), member);
		} else if (!found.added() && found.has(Opcodes.ACC_STATIC) != isStatic) {
			report(LinkProblem.Kind.INCOMPATIBLE_CLASS, found.declaring(), member);
		} else if (write && !found.added() && found.has(Opcodes.ACC_FINAL) && (viaHandle || !mayWriteFinal(found, isStatic))) {
			report(LinkProblem.Kind.NOT_ACCESSIBLE, found.declaring(), member);
		}
	}

	/** Only the declaring class writes a final field, and since Java 9's class files only while initialising. */
	private boolean mayWriteFinal(MemberResolver.Found field, boolean isStatic) {
		return field.declaring().equals(name) && (version < Opcodes.V9 || method.equals(isStatic ? "<clinit>" : "<init>"));
	}

	private void invoke(int opcode, String owner, String called, String descriptor, boolean onInterface) {
		if (!classRef(owner)) return;
		String member = called + descriptor;
		boolean array = owner.startsWith("[");
		String target = array ? MemberResolver.OBJECT : owner;
		Hierarchy hierarchy = resolver.hierarchy(target);
		if (hierarchy == null) return;
		boolean isInterface = (hierarchy.self().access() & Opcodes.ACC_INTERFACE) != 0;
		if (isInterface != onInterface) {
			report(LinkProblem.Kind.INCOMPATIBLE_CLASS, owner, member);
			return;
		}
		if (opcode == Opcodes.INVOKEVIRTUAL && signaturePolymorphic(target, hierarchy.self(), called)) {
			descriptor(descriptor);
			return;
		}
		boolean constructor = called.equals("<init>");
		MemberResolver.Lookup lookup = constructor ? resolver.declared(target, member) : resolver.method(target, member);
		MemberResolver.Found found = found(lookup, LinkProblem.Kind.MISSING_METHOD, owner, member);
		// Every array type has a public clone(), whatever Object's is.
		if (found == null || array && member.equals("clone()Ljava/lang/Object;")) return;
		if (!resolver.accessible(self, target, found)) {
			report(LinkProblem.Kind.NOT_ACCESSIBLE, found.declaring(), member);
		} else if (!found.added() && found.has(Opcodes.ACC_STATIC) != (opcode == Opcodes.INVOKESTATIC)) {
			report(LinkProblem.Kind.INCOMPATIBLE_CLASS, found.declaring(), member);
		} else if (opcode == Opcodes.INVOKESPECIAL && !constructor) {
			superCall(owner, isInterface, member);
		}
	}

	/** A {@code super} call selects from the direct superclass, whichever superclass the code names. */
	private void superCall(String owner, boolean isInterface, String member) {
		boolean fromSuperclass = !isInterface && !owner.equals(name) && self.extendsClass(owner);
		String start = fromSuperclass ? self.self().superName() : owner;
		MemberResolver.Found selected = resolver.method(start, member).found();
		if (selected != null && selected.has(Opcodes.ACC_ABSTRACT)) {
			report(LinkProblem.Kind.ABSTRACT_METHOD, selected.declaring(), member);
		}
	}

	private static boolean signaturePolymorphic(String owner, ClassInfo info, String called) {
		if (!owner.equals("java/lang/invoke/MethodHandle") && !owner.equals("java/lang/invoke/VarHandle")) return false;
		int flags = Opcodes.ACC_NATIVE | Opcodes.ACC_VARARGS;
		return info.methods().entrySet().stream().anyMatch(method -> (method.getValue() & flags) == flags
				&& method.getKey().startsWith(called + "([Ljava/lang/Object;)"));
	}

	private void handle(Handle handle) {
		String owner = handle.getOwner();
		String member = handle.getName();
		String type = handle.getDesc();
		boolean onInterface = handle.isInterface();
		switch (handle.getTag()) {
			case Opcodes.H_GETFIELD -> field(owner, member, type, false, false, true);
			case Opcodes.H_GETSTATIC -> field(owner, member, type, true, false, true);
			case Opcodes.H_PUTFIELD -> field(owner, member, type, false, true, true);
			case Opcodes.H_PUTSTATIC -> field(owner, member, type, true, true, true);
			case Opcodes.H_INVOKEVIRTUAL -> invoke(Opcodes.INVOKEVIRTUAL, owner, member, type, onInterface);
			case Opcodes.H_INVOKESTATIC -> invoke(Opcodes.INVOKESTATIC, owner, member, type, onInterface);
			case Opcodes.H_INVOKESPECIAL, Opcodes.H_NEWINVOKESPECIAL -> invoke(Opcodes.INVOKESPECIAL, owner, member, type, onInterface);
			case Opcodes.H_INVOKEINTERFACE -> invoke(Opcodes.INVOKEINTERFACE, owner, member, type, onInterface);
			default -> {
				// ASM passes on whatever tag the file has; the virtual machine refuses such a class as a whole.
			}
		}
		descriptor(type);
	}

	private void constant(Object constant, int nesting) {
		if (constant instanceof Type type) {
			if (type.getSort() == Type.METHOD) descriptor(type.getDescriptor());
			else if (type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY) classRef(type.getInternalName());
		} else if (constant instanceof Handle handle) {
			handle(handle);
		} else if (constant instanceof ConstantDynamic dynamic && nesting < MAX_NESTING) {
			handle(dynamic.getBootstrapMethod());
			descriptor(dynamic.getDescriptor());
			for (int i = 0; i < dynamic.getBootstrapMethodArgumentCount(); i++) {
				constant(dynamic.getBootstrapMethodArgument(i), nesting + 1);
			}
		}
	}

	/**
	 * A lambda or method reference makes a class at run time: abstract methods of its interfaces that the class does not
	 * get (as when an interface's method has been renamed) fail only when called, so this is not part of linking.
	 */
	void lambda(InvokeDynamicInsnNode dynamic) {
		boolean alternative = dynamic.bsm.getName().equals("altMetafactory");
		if (!dynamic.bsm.getOwner().equals(LAMBDAS) || !alternative && !dynamic.bsm.getName().equals("metafactory")) return;
		Object[] arguments = dynamic.bsmArgs;
		String made = dynamic.desc.substring(dynamic.desc.indexOf(')') + 1);
		if (!made.startsWith("L") || !made.endsWith(";") || arguments.length == 0 || !(arguments[0] instanceof Type erased)
				|| erased.getSort() != Type.METHOD) return;
		List<String> interfaces = new ArrayList<>(List.of(made.substring(1, made.length() - 1)));
		Map<String, Integer> methods = new LinkedHashMap<>();
		methods.put(dynamic.name + erased.getDescriptor(), Opcodes.ACC_PUBLIC);
		if (alternative) extras(dynamic.name, arguments, interfaces, methods);
		for (String each : interfaces) {
			ClassInfo info = resolver.info(each);
			if (info == null || (info.access() & Opcodes.ACC_INTERFACE) == 0) return;
		}
		ClassInfo lambda = new ClassInfo(0, MemberResolver.OBJECT, interfaces, methods, Map.of(), null, List.of(), null, Set.of(), false);
		ClassChecks.unimplemented(resolver, in, Hierarchy.of(name + "$$Lambda", lambda, resolver::info), out);
	}

	/** {@code altMetafactory}'s marker interfaces (flag 2) and bridge methods (flag 4), each list after its length. */
	private static void extras(String called, Object[] arguments, List<String> interfaces, Map<String, Integer> methods) {
		if (arguments.length < 4 || !(arguments[3] instanceof Integer flags)) return;
		int next = 4;
		if ((flags & 2) != 0 && next < arguments.length && arguments[next] instanceof Integer count) {
			for (next++; count > 0 && next < arguments.length; next++, count--) {
				if (arguments[next] instanceof Type marker && marker.getSort() == Type.OBJECT) interfaces.add(marker.getInternalName());
			}
		}
		if ((flags & 4) != 0 && next < arguments.length && arguments[next] instanceof Integer count) {
			for (next++; count > 0 && next < arguments.length; next++, count--) {
				if (arguments[next] instanceof Type bridge && bridge.getSort() == Type.METHOD) {
					methods.put(called + bridge.getDescriptor(), Opcodes.ACC_PUBLIC);
				}
			}
		}
	}
}
