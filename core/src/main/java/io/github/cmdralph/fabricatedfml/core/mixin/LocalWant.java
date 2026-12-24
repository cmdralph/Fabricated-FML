package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Variable;

/**
 * What a handler takes of a method's variables at one instruction, chosen as Mixin and MixinExtras choose it: one that an
 * annotation tells by type, ordinal, index or name, or all that {@code @Inject} captures.
 */
final class LocalWant {
	private static final String SUGAR = Annotations.EXTRAS_PACKAGE + "sugar/";
	private static final String REFERENCE = "com/llamalad7/mixinextras/sugar/ref/Local";

	/** The types to capture in turn, one of them null where any will do; null where one variable is chosen. */
	private final List<String> captured;
	/** The descriptor of the variable chosen, null where it can't be told. */
	private final String type;
	private final int ordinal;
	private final int index;
	private final List<String> names;
	private final boolean argsOnly;

	private LocalWant(List<String> captured, String type, AnnotationNode annotation) {
		this.captured = captured;
		this.type = type;
		ordinal = Annotations.number(annotation, "ordinal", -1);
		index = Annotations.number(annotation, "index", -1);
		names = Annotations.strings(annotation, "name");
		argsOnly = Annotations.flag(annotation, "argsOnly");
	}

	/** The variable that the annotation of {@code @ModifyVariable} or {@code @Local} tells apart. */
	static LocalWant chosen(AnnotationNode annotation, String type) {
		return new LocalWant(null, type, annotation);
	}

	/** The variable that {@code @ModifyVariable} changes; null for another injector. */
	static LocalWant changed(String mixin, String target, MethodNode handler, AnnotationNode injector) {
		if (InjectorType.of(injector) != InjectorType.MODIFY_VARIABLE) return null;
		return chosen(injector, retyped(Type.getReturnType(handler.desc).getDescriptor(), mixin, target));
	}

	/** Hooks leave the arguments as they are. */
	boolean isArgsOnly() {
		return argsOnly;
	}

	boolean isNamed() {
		return !names.isEmpty();
	}

	/** Whether nothing but the name chooses it. */
	boolean goesByName() {
		return isNamed() && ordinal < 0 && index < 0;
	}

	/**
	 * All that a handler takes of the variables beyond the arguments, which hooks may change.
	 *
	 * @param mixin whose own type stands for the target's
	 */
	static List<LocalWant> of(String mixin, String target, MethodNode handler, AnnotationNode injector, MethodNode method) {
		InjectorType kind = InjectorType.of(injector);
		Type[] parameters = Type.getArgumentTypes(handler.desc);
		List<LocalWant> wants = new ArrayList<>();
		List<String> own = new ArrayList<>();
		for (int i = 0; i < parameters.length; i++) {
			AnnotationNode sugar = annotation(handler, i, SUGAR);
			if (sugar == null) {
				boolean coerced = annotation(handler, i, Annotations.INJECTION_PACKAGE + "Coerce;") != null;
				own.add(coerced ? null : retyped(parameters[i].getDescriptor(), mixin, target));
			} else if (sugar.desc.equals(SUGAR + "Local;")) {
				String type = variable(handler, i, parameters[i]);
				LocalWant local = chosen(sugar, type == null ? null : retyped(type, mixin, target));
				if (!local.argsOnly) wants.add(local);
			}
		}
		// What is captured follows the method's arguments and the CallbackInfo; PRINT only prints.
		int first = Type.getArgumentTypes(method.desc).length + 1;
		String capture = Annotations.constant(injector, "locals", "NO_CAPTURE");
		if (kind == InjectorType.INJECT && capture.startsWith("CAPTURE") && own.size() > first) {
			wants.add(new LocalWant(own.subList(first, own.size()), null, null));
		}
		return wants;
	}

	private static String retyped(String desc, String mixin, String target) {
		return desc.replace("L" + mixin + ";", "L" + target + ";");
	}

	/** The annotation of a parameter whose descriptor starts so, or null. */
	private static AnnotationNode annotation(MethodNode handler, int parameter, String prefix) {
		AnnotationNode found = annotation(handler.visibleParameterAnnotations, parameter, prefix);
		return found != null ? found : annotation(handler.invisibleParameterAnnotations, parameter, prefix);
	}

	private static AnnotationNode annotation(List<AnnotationNode>[] annotations, int parameter, String prefix) {
		if (annotations == null || parameter >= annotations.length || annotations[parameter] == null) return null;
		for (AnnotationNode annotation : annotations[parameter]) {
			if (annotation.desc.startsWith(prefix)) return annotation;
		}
		return null;
	}

	/** The type of the variable a parameter stands for; a reference to one may be written to it. */
	private static String variable(MethodNode handler, int parameter, Type declared) {
		if (declared.getSort() != Type.OBJECT || !declared.getInternalName().startsWith(REFERENCE)) return declared.getDescriptor();
		return switch (declared.getInternalName().substring(REFERENCE.length())) {
			case "BooleanRef" -> "Z";
			case "ByteRef" -> "B";
			case "CharRef" -> "C";
			case "DoubleRef" -> "D";
			case "FloatRef" -> "F";
			case "IntRef" -> "I";
			case "LongRef" -> "J";
			case "ShortRef" -> "S";
			default -> referred(handler, parameter);
		};
	}

	/** What a {@code LocalRef<T>} is of, as the handler's signature says. */
	private static String referred(MethodNode handler, int parameter) {
		if (handler.signature == null) return null;
		Erasure found = new Erasure();
		new SignatureReader(handler.signature).accept(new SignatureVisitor(Opcodes.ASM9) {
			private int at = -1;

			@Override
			public SignatureVisitor visitParameterType() {
				if (++at != parameter) return new SignatureVisitor(Opcodes.ASM9) { };
				return new SignatureVisitor(Opcodes.ASM9) {
					@Override
					public SignatureVisitor visitTypeArgument(char wildcard) {
						return found;
					}
				};
			}
		});
		return found.desc;
	}

	/** The descriptor of one type of a signature, without its own type arguments. */
	private static final class Erasure extends SignatureVisitor {
		private String arrays = "";
		private String desc;

		Erasure() {
			super(Opcodes.ASM9);
		}

		@Override
		public SignatureVisitor visitArrayType() {
			arrays += "[";
			return this;
		}

		@Override
		public void visitBaseType(char descriptor) {
			desc = arrays + descriptor;
		}

		@Override
		public void visitClassType(String name) {
			desc = arrays + "L" + name + ";";
		}

		@Override
		public SignatureVisitor visitTypeArgument(char wildcard) {
			return new SignatureVisitor(Opcodes.ASM9) { };
		}
	}

	/**
	 * Whether what isn't found where Mixin finds these variables may be there all the same: the type wanted isn't known, or a
	 * variable there may be of another type than the one told, as {@link MadeUpTable#isVague} says.
	 */
	boolean mayBeThere(MixinLocals locals, Variable[] found) {
		if (captured == null && type == null) return true;
		// The arguments are of the types that the method declares.
		for (int slot = locals.firstLocal(); slot < found.length; slot++) {
			if (found[slot] != null && MadeUpTable.isVague(found[slot].desc())) return true;
		}
		return false;
	}

	/** What is taken where Mixin finds these variables; nothing where it finds none or can't tell which. */
	List<Variable> of(MixinLocals locals, Variable[] found) {
		if (captured != null) return captured(locals, found);
		Variable[] looked = argsOnly ? locals.arguments() : found;
		int first = locals.firstArgument();
		List<Variable> chosen = new ArrayList<>();
		boolean isImplicit = ordinal < 0 && index < first && names.isEmpty();
		int count = 0;
		for (int slot = 0; slot < looked.length; slot++) {
			Variable variable = looked[slot];
			if (variable == null) continue;
			boolean fits = type == null || type.equals(variable.desc());
			// An ordinal counts the variables of the type from the first slot, this included.
			int ordinalHere = fits ? count++ : -1;
			if (!fits || slot < first) continue;
			boolean matches = isImplicit || (ordinal > -1 ? type == null || ordinal == ordinalHere
					: index >= first ? index == slot : names.contains(called(variable)));
			if (!matches) continue;
			chosen.add(variable);
			// One whose type can't be told may be any of them.
			if (!isImplicit && !(type == null && ordinal > -1)) break;
		}
		return isImplicit && type != null && chosen.size() != 1 ? List.of() : chosen;
	}

	/** The name Mixin knows a variable by: where no table says one, {@code var} and the slot. */
	private static String called(Variable variable) {
		return variable.name() != null ? variable.name() : "var" + variable.slot();
	}

	private List<Variable> captured(MixinLocals locals, Variable[] found) {
		List<Variable> taken = new ArrayList<>();
		for (int slot = locals.firstLocal(); slot < found.length && taken.size() < captured.size(); slot++) {
			Variable variable = found[slot];
			if (variable == null) continue;
			String wanted = captured.get(taken.size());
			if (wanted != null && !wanted.equals(variable.desc())) return List.of();
			taken.add(variable);
		}
		return taken.size() == captured.size() ? taken : List.of();
	}
}
