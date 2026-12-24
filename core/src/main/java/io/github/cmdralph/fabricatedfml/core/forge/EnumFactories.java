package io.github.cmdralph.fabricatedfml.core.forge;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.InstructionAdapter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Writes the static {@code create} methods of an enum that implements {@code IExtensibleEnum}, the game's or a mod's: they
 * add a constant when the game runs. Ported from Forge's {@code RuntimeEnumExtender} (see NOTICE), with its checks and
 * messages; the frames that it has computed are written here.
 */
final class EnumFactories implements ClassPass {
	private static final String EXTENSIBLE = "net/minecraftforge/common/IExtensibleEnum";
	/** Named, as the classes are there only when the game runs. */
	private static final String UNSAFE = "net/minecraftforge/fml/unsafe/UnsafeHacks";
	private static final String ARRAYS = "org/apache/commons/lang3/ArrayUtils";
	private static final Type STRING = Type.getType(String.class);
	/** What a compiler gives the array of values. */
	private static final int VALUES = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;

	@Override
	public boolean handles(String name, Side side) {
		return !name.startsWith("net/minecraftforge/") && !name.startsWith("com/mojang/");
	}

	@Override
	public boolean apply(ClassNode type, Side side, Names.Supertypes supertypes) throws RefusedClassException {
		if ((type.access & Opcodes.ACC_ENUM) == 0 || !type.interfaces.contains(EXTENSIBLE)) return false;
		List<MethodNode> factories = type.methods.stream()
				.filter(method -> (method.access & Opcodes.ACC_STATIC) != 0 && method.name.equals("create"))
				.toList();
		if (factories.isEmpty()) {
			throw new RefusedClassException("IExtensibleEnum has no candidate factory methods: " + type.name.replace('/', '.'));
		}
		Type self = Type.getObjectType(type.name);
		String array = "[" + self.getDescriptor();
		FieldNode values = type.fields.stream().filter(field -> field.desc.equals(array) && (field.access & VALUES) == VALUES).findFirst().orElse(null);
		Set<String> constructors = type.methods.stream().filter(method -> method.name.equals("<init>")).map(method -> method.desc).collect(Collectors.toSet());
		for (MethodNode factory : factories) {
			Type[] arguments = Type.getArgumentTypes(factory.desc);
			if (arguments.length == 0 || !arguments[0].equals(STRING)) {
				throw refused(type, "Enum has create method without String as first parameter: " + factory.name + factory.desc);
			}
			if (!Type.getReturnType(factory.desc).equals(self)) {
				throw refused(type, "Enum has create method with incorrect return type: " + factory.name + factory.desc);
			}
			String constructor = constructor(arguments);
			if (!constructors.contains(constructor)) throw refused(type, "Enum has create method with no matching constructor: " + constructor);
			if (values == null) throw refused(type, "Enum has create method but we could not find $VALUES");
			// So that the compiled code doesn't keep the array as it was.
			values.access &= ~Opcodes.ACC_FINAL;
			write(factory, self, values.name, constructor);
		}
		return true;
	}

	private static RefusedClassException refused(ClassNode type, String why) {
		return new RefusedClassException(why + " (enum " + type.name.replace('/', '.') + ")");
	}

	/** An enum's constructor takes the name and the ordinal before what it declares. */
	private static String constructor(Type[] factory) {
		List<Type> arguments = new ArrayList<>(List.of(factory));
		arguments.add(1, Type.INT_TYPE);
		return Type.getMethodDescriptor(Type.VOID_TYPE, arguments.toArray(Type[]::new));
	}

	/**
	 * Returns the constant of that name, whatever its case, and otherwise makes one: {@code new E(name, $VALUES.length,
	 * arguments...)}, added to the values, the caches of the enum's class cleared and {@code init()} called.
	 */
	private static void write(MethodNode factory, Type self, String values, String constructor) {
		Type[] arguments = Type.getArgumentTypes(factory.desc);
		String array = "[" + self.getDescriptor();
		int size = (Type.getArgumentsAndReturnSizes(factory.desc) >> 2) - 1;
		// The slot after the arguments stays empty, as in Forge's.
		int index = size + 1;
		int made = size + 2;
		Object[] locals = locals(arguments);

		factory.access |= Opcodes.ACC_SYNCHRONIZED;
		factory.instructions.clear();
		factory.tryCatchBlocks.clear();
		factory.localVariables = null;
		factory.visibleLocalVariableAnnotations = null;
		factory.invisibleLocalVariableAnnotations = null;
		InstructionAdapter code = new InstructionAdapter(factory);
		Label body = new Label();
		Label next = new Label();
		Label test = new Label();

		code.iconst(0);
		code.store(index, Type.INT_TYPE);
		code.goTo(test);
		mark(code, body, locals);
		code.getstatic(self.getInternalName(), values, array);
		code.load(index, Type.INT_TYPE);
		code.aload(self);
		code.invokevirtual("java/lang/Enum", "name", "()Ljava/lang/String;", false);
		code.load(0, STRING);
		code.invokevirtual(STRING.getInternalName(), "equalsIgnoreCase", "(Ljava/lang/String;)Z", false);
		code.ifeq(next);
		code.getstatic(self.getInternalName(), values, array);
		code.load(index, Type.INT_TYPE);
		code.aload(self);
		code.areturn(self);
		mark(code, next, locals);
		code.iinc(index, 1);
		mark(code, test, locals);
		code.load(index, Type.INT_TYPE);
		code.getstatic(self.getInternalName(), values, array);
		code.arraylength();
		code.ificmplt(body);

		code.anew(self);
		code.dup();
		code.load(0, STRING);
		code.getstatic(self.getInternalName(), values, array);
		code.arraylength();
		for (int i = 1, slot = 1; i < arguments.length; slot += arguments[i].getSize(), i++) code.load(slot, arguments[i]);
		code.invokespecial(self.getInternalName(), "<init>", constructor, false);
		code.store(made, self);
		code.getstatic(self.getInternalName(), values, array);
		code.load(made, self);
		code.invokestatic(ARRAYS, "add", "([Ljava/lang/Object;Ljava/lang/Object;)[Ljava/lang/Object;", false);
		code.checkcast(Type.getType(array));
		code.putstatic(self.getInternalName(), values, array);
		code.visitLdcInsn(self);
		code.invokestatic(UNSAFE, "cleanEnumCache", "(Ljava/lang/Class;)V", false);
		code.load(made, self);
		code.invokeinterface(EXTENSIBLE, "init", "()V");
		code.load(made, self);
		code.areturn(self);
		// The most is on the stack where the constructor is called.
		code.visitMaxs(size + 3, size + 3);
	}

	/** What the variables hold where the loop jumps to: the arguments, the empty slot and the index. */
	private static Object[] locals(Type[] arguments) {
		List<Object> locals = new ArrayList<>();
		for (Type argument : arguments) {
			locals.add(switch (argument.getSort()) {
				case Type.BOOLEAN, Type.CHAR, Type.BYTE, Type.SHORT, Type.INT -> Opcodes.INTEGER;
				case Type.FLOAT -> Opcodes.FLOAT;
				case Type.LONG -> Opcodes.LONG;
				case Type.DOUBLE -> Opcodes.DOUBLE;
				default -> argument.getInternalName();
			});
		}
		locals.add(Opcodes.TOP);
		locals.add(Opcodes.INTEGER);
		return locals.toArray();
	}

	private static void mark(InstructionAdapter code, Label label, Object[] locals) {
		code.mark(label);
		code.visitFrame(Opcodes.F_FULL, locals.length, locals, 0, new Object[0]);
	}
}
