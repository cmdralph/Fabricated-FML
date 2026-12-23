package io.github.cmdralph.fabricatedfml.core.enums;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What the platform's patch does to one of the game's enums so that it takes added constants, as far as nothing else of
 * the runtime does it. Some enums are abstract in the game, each constant with a body of its own; the platform gives the
 * enum itself bodies that ask something a new constant is made with. The build reads this from the patched class.
 *
 * @param methods      the abstract methods, which get the platform's bodies, so that the enum can have constants of its own
 * @param fields       name to descriptor of the fields that are needed for this and that nothing else adds
 * @param constructors by descriptor, for each constructor that nothing else adds, the fields it keeps its own parameters
 *                     in, in their order
 * @param pathNames    whether a constant keeps the name it is given with {@code /} for {@code :}
 * @param lacks        why no constant can be added all the same, or null
 */
public record EnumPatch(List<Delegate> methods, Map<String, String> fields, Map<String, List<String>> constructors, boolean pathNames, String lacks) {
	/** For an enum that takes constants as it is. */
	public static final EnumPatch NONE = new EnumPatch(List.of(), Map.of(), Map.of(), false, null);

	/**
	 * A method that returns what the same method of a field's value answers.
	 *
	 * @param field the field, whose type is the interface {@code type}
	 * @param call  the method of that interface, of the same descriptor
	 */
	public record Delegate(String name, String descriptor, String field, String type, String call) {
	}

	public EnumPatch {
		methods = List.copyOf(methods);
		fields = Collections.unmodifiableMap(new TreeMap<>(fields));
		constructors = Collections.unmodifiableMap(new TreeMap<>(constructors));
	}

	public static EnumPatch lacking(String why) {
		return new EnumPatch(List.of(), Map.of(), Map.of(), false, why);
	}

	/** @throws IllegalStateException when the class hasn't a method that is to get a body */
	void apply(ClassNode node) {
		for (Delegate delegate : methods) {
			MethodNode method = node.methods.stream().filter(one -> one.name.equals(delegate.name()) && one.desc.equals(delegate.descriptor())).findFirst()
					.orElseThrow(() -> new IllegalStateException(node.name.replace('/', '.') + " has no " + delegate.name() + delegate.descriptor()));
			node.access &= ~Opcodes.ACC_ABSTRACT;
			method.access &= ~Opcodes.ACC_ABSTRACT;
			body(node, method, delegate);
		}
		fields.forEach((name, descriptor) -> {
			if (node.fields.stream().noneMatch(field -> field.name.equals(name))) {
				node.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, name, descriptor, null, null));
			}
		});
		constructors.forEach((descriptor, kept) -> {
			if (node.methods.stream().noneMatch(method -> method.name.equals("<init>") && method.desc.equals(descriptor))) {
				node.methods.add(constructor(node.name, descriptor, kept));
			}
		});
	}

	private static void body(ClassNode node, MethodNode method, Delegate delegate) {
		Type type = Type.getObjectType(delegate.type());
		method.instructions.clear();
		GeneratorAdapter code = new GeneratorAdapter(method, method.access, method.name, method.desc);
		code.loadThis();
		code.getField(Type.getObjectType(node.name), delegate.field(), type);
		code.loadArgs();
		code.invokeInterface(type, new Method(delegate.call(), method.desc));
		code.returnValue();
		method.maxLocals = Type.getArgumentsAndReturnSizes(method.desc) >> 2;
		method.maxStack = Math.max(2, method.maxLocals);
	}

	/** {@code super(name, ordinal)}, then each of the other parameters into its field. */
	private static MethodNode constructor(String owner, String descriptor, List<String> kept) {
		MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE, "<init>", descriptor, null, null);
		GeneratorAdapter code = new GeneratorAdapter(method, method.access, method.name, method.desc);
		code.loadThis();
		code.loadArg(0);
		code.loadArg(1);
		code.invokeConstructor(Type.getObjectType("java/lang/Enum"), new Method("<init>", "(Ljava/lang/String;I)V"));
		Type[] types = Type.getArgumentTypes(descriptor);
		for (int i = 0; i < kept.size(); i++) {
			code.loadThis();
			code.loadArg(i + 2);
			code.putField(Type.getObjectType(owner), kept.get(i), types[i + 2]);
		}
		code.returnValue();
		method.maxLocals = Type.getArgumentsAndReturnSizes(descriptor) >> 2;
		method.maxStack = 3;
		return method;
	}

	Map<String, Object> write() {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("methods", methods.stream().map(one -> List.of(one.name(), one.descriptor(), one.field(), one.type(), one.call())).toList());
		json.put("fields", fields);
		json.put("constructors", constructors);
		json.put("pathNames", pathNames);
		json.put("lacks", lacks);
		return json;
	}

	static EnumPatch read(Object written) throws JsonException {
		if (!(written instanceof Map<?, ?> json) || !(json.get("methods") instanceof List<?> list) || !(json.get("fields") instanceof Map<?, ?> fields)
				|| !(json.get("constructors") instanceof Map<?, ?> constructors) || !(json.get("pathNames") instanceof Boolean pathNames)) {
			throw new JsonException("A patch of the table is incomplete");
		}
		List<Delegate> methods = new ArrayList<>();
		for (Object one : list) {
			if (!(one instanceof List<?> parts) || parts.size() != 5) throw new JsonException("A method of the table is incomplete");
			methods.add(new Delegate(text(parts.get(0)), text(parts.get(1)), text(parts.get(2)), text(parts.get(3)), text(parts.get(4))));
		}
		Map<String, String> added = new TreeMap<>();
		for (Map.Entry<?, ?> one : fields.entrySet()) added.put(text(one.getKey()), text(one.getValue()));
		Map<String, List<String>> built = new TreeMap<>();
		for (Map.Entry<?, ?> one : constructors.entrySet()) {
			if (!(one.getValue() instanceof List<?> kept)) throw new JsonException("A constructor of the table is incomplete");
			built.put(text(one.getKey()), kept.stream().map(String::valueOf).toList());
		}
		return new EnumPatch(methods, added, built, pathNames, json.get("lacks") instanceof String lacks ? lacks : null);
	}

	private static String text(Object value) throws JsonException {
		if (value instanceof String text) return text;
		throw new JsonException("A patch of the table has no text where it needs one");
	}
}
