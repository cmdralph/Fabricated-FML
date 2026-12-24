package io.github.cmdralph.fabricatedfml.core.forge;

import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Gives each class of events a listener list of its own in a static field, and answers to {@code isCancelable} and
 * {@code hasResult} from its annotations, so that posting an event looks nothing up. Ported from EventBus's
 * {@code EventSubclassTransformer} (see NOTICE).
 */
final class EventClasses implements ClassPass {
	private static final String API = "net/minecraftforge/eventbus/api/";
	private static final String EVENT = API + "Event";
	private static final String CANCELABLE = "L" + API + "Cancelable;";
	private static final String HAS_RESULT = "L" + API + "Event$HasResult;";
	private static final String LIST = "net/minecraftforge/eventbus/ListenerList";
	private static final String LIST_TYPE = "L" + LIST + ";";
	private static final String FIELD = "LISTENER_LIST";
	private static final String GETTER = "getListenerList";
	private static final String GETTER_DESCRIPTOR = "()" + LIST_TYPE;
	/** Longer chains of superclasses are a jar that goes round; real events have a dozen at most. */
	private static final int MAX_DEPTH = 1000;

	@Override
	public boolean handles(String name, Side side) {
		return isOfTheBus(name);
	}

	/** What EventBus looks at: neither the game, nor Mojang's libraries, nor a class without a package. */
	static boolean isOfTheBus(String name) {
		return name.indexOf('/') >= 0 && !name.startsWith("net/minecraft/") && !name.startsWith("com/mojang/");
	}

	@Override
	public boolean apply(ClassNode type, Side side, Names.Supertypes supertypes) throws RefusedClassException {
		if (type.name.equals(EVENT)) {
			for (MethodNode method : type.methods) {
				if ((method.name.equals("isCancelable") || method.name.equals("hasResult")) && method.desc.equals("()Z")) {
					answer(method, false);
				}
			}
			addList(type, false);
			return true;
		}
		if (!isEvent(type, supertypes)) return false;
		boolean hasList = declaresPublic(type, GETTER, GETTER_DESCRIPTOR);
		boolean isCancelable = declaresPublic(type, "isCancelable", "()Z");
		boolean hasResult = declaresPublic(type, "hasResult", "()Z");
		int methods = type.methods.size();
		for (AnnotationNode annotation : type.visibleAnnotations == null ? List.<AnnotationNode>of() : type.visibleAnnotations) {
			if (!hasResult && annotation.desc.equals(HAS_RESULT)) {
				add(type, "hasResult", true);
				hasResult = true;
			} else if (!isCancelable && annotation.desc.equals(CANCELABLE)) {
				add(type, "isCancelable", true);
				isCancelable = true;
			}
		}
		// Event's own answers are final only in effect: its first subclasses say no for all below them.
		if (EVENT.equals(type.superName)) {
			if (!hasResult) add(type, "hasResult", false);
			if (!isCancelable) add(type, "isCancelable", false);
		}
		if (method(type, "<init>", "()V") == null) addConstructor(type);
		if (!hasList) addList(type, true);
		return !hasList || type.methods.size() != methods;
	}

	private static boolean isEvent(ClassNode type, Names.Supertypes supertypes) throws RefusedClassException {
		String above = type.superName;
		for (int depth = 0; depth < MAX_DEPTH; depth++) {
			if (EVENT.equals(above)) return true;
			if (above == null || above.equals("java/lang/Object")) return false;
			List<String> next = supertypes.of(above);
			above = next.isEmpty() ? null : next.get(0);
		}
		throw new RefusedClassException("The superclasses of " + type.name.replace('/', '.') + " go round or are more than " + MAX_DEPTH);
	}

	private static MethodNode method(ClassNode type, String name, String descriptor) {
		return type.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor)).findFirst().orElse(null);
	}

	private static boolean declaresPublic(ClassNode type, String name, String descriptor) {
		return type.methods.stream()
				.anyMatch(method -> (method.access & Opcodes.ACC_PUBLIC) != 0 && method.name.equals(name) && method.desc.equals(descriptor));
	}

	private static void add(ClassNode type, String name, boolean answer) {
		MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, name, "()Z", null, null);
		answer(method, answer);
		type.methods.add(method);
	}

	private static void answer(MethodNode method, boolean answer) {
		clear(method);
		method.instructions.add(new InsnNode(answer ? Opcodes.ICONST_1 : Opcodes.ICONST_0));
		method.instructions.add(new InsnNode(Opcodes.IRETURN));
		method.maxStack = 1;
		method.maxLocals = 1;
	}

	private static void clear(MethodNode method) {
		method.instructions.clear();
		method.tryCatchBlocks.clear();
		method.localVariables = null;
		method.visibleLocalVariableAnnotations = null;
		method.invisibleLocalVariableAnnotations = null;
	}

	/** EventBus makes each event once through this to find its list. */
	private static void addConstructor(ClassNode type) {
		MethodNode constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		constructor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		constructor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, type.superName, "<init>", "()V", false));
		constructor.instructions.add(new InsnNode(Opcodes.RETURN));
		constructor.maxStack = 1;
		constructor.maxLocals = 1;
		type.methods.add(constructor);
	}

	/**
	 * {@code private static final ListenerList LISTENER_LIST}, made as the class is initialised, and the getter that returns
	 * it.
	 *
	 * @param hasParent whether the list hands on to that of the superclass, as all do but that of {@code Event}
	 */
	private static void addList(ClassNode type, boolean hasParent) {
		type.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, FIELD, LIST_TYPE, null, null));
		InsnList make = new InsnList();
		make.add(new TypeInsnNode(Opcodes.NEW, LIST));
		make.add(new InsnNode(Opcodes.DUP));
		if (hasParent) {
			make.add(new LdcInsnNode(Type.getObjectType(type.name)));
			make.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getSuperclass", "()Ljava/lang/Class;", false));
			make.add(new MethodInsnNode(Opcodes.INVOKESTATIC, API + "EventListenerHelper", GETTER, "(Ljava/lang/Class;)" + LIST_TYPE, false));
		}
		make.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, LIST, "<init>", hasParent ? "(" + LIST_TYPE + ")V" : "()V", false));
		make.add(new FieldInsnNode(Opcodes.PUTSTATIC, type.name, FIELD, LIST_TYPE));
		initialise(type, make, hasParent ? 3 : 2);

		MethodNode getter = method(type, GETTER, GETTER_DESCRIPTOR);
		if (getter == null) {
			getter = new MethodNode(Opcodes.ACC_PUBLIC, GETTER, GETTER_DESCRIPTOR, null, null);
			type.methods.add(getter);
		}
		clear(getter);
		getter.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, type.name, FIELD, LIST_TYPE));
		getter.instructions.add(new InsnNode(Opcodes.ARETURN));
		getter.maxStack = 1;
		getter.maxLocals = 1;
	}

	/** Puts the code, which has no jumps and leaves nothing behind, at the start of the static initialiser. */
	private static void initialise(ClassNode type, InsnList code, int stack) {
		MethodNode initialiser = method(type, "<clinit>", "()V");
		if (initialiser == null) {
			initialiser = new MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
			code.add(new InsnNode(Opcodes.RETURN));
			type.methods.add(initialiser);
		}
		initialiser.instructions.insert(code);
		initialiser.maxStack = Math.max(initialiser.maxStack, stack);
	}
}
