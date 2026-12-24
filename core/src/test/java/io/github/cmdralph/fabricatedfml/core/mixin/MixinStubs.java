package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.List;

/**
 * Sources of the annotations and types mixins are written with, as far as the checker reads them: core depends on neither
 * Mixin nor MixinExtras, so tests compile mixins against these.
 */
final class MixinStubs {
	private static final String MIXIN = "org.spongepowered.asm.mixin";
	private static final String INJECTION = MIXIN + ".injection";
	private static final String EXTRAS = "com.llamalad7.mixinextras";
	private static final String COUNTS = "int require() default -1; int expect() default 1; int allow() default -1; ";

	private MixinStubs() {
	}

	static List<String> sources() {
		List<String> sources = new ArrayList<>();
		sources.add(annotation(MIXIN, "Mixin",
				"Class<?>[] value() default {}; String[] targets() default {}; int priority() default 1000;"));
		sources.add(annotation(MIXIN, "Shadow", "String prefix() default \"shadow$\"; String[] aliases() default {};"));
		sources.add(annotation(MIXIN, "Overwrite", "String[] aliases() default {};"));
		sources.add(annotation(MIXIN, "Implements", "Interface[] value();"));
		sources.add(annotation(MIXIN, "Interface", "Class<?> iface(); String prefix();"));
		for (String marker : new String[] {"Unique", "Final", "Mutable", "Dynamic", "Pseudo", "Intrinsic"}) {
			sources.add(annotation(MIXIN, marker, ""));
		}
		sources.add(annotation(MIXIN + ".gen", "Accessor", "String value() default \"\";"));
		sources.add(annotation(MIXIN + ".gen", "Invoker", "String value() default \"\";"));
		sources.add(annotation(INJECTION, "At", """
				String value(); String slice() default ""; String target() default ""; String[] args() default {};
				int ordinal() default -1; int opcode() default -1; int by() default 0;
				Shift shift() default Shift.NONE; enum Shift { NONE, BEFORE, AFTER, BY }"""));
		sources.add(annotation(INJECTION, "Slice", "String id() default \"\"; At from() default @At(\"HEAD\"); At to() default @At(\"TAIL\");"));
		sources.add(annotation(INJECTION, "Constant", """
				boolean nullValue() default false; int intValue() default 0; float floatValue() default 0;
				long longValue() default 0; double doubleValue() default 0; String stringValue() default "";
				Class<?> classValue() default Object.class; int ordinal() default -1; String slice() default "";"""));
		sources.add(annotation(INJECTION, "Group", "String name() default \"default\"; int min() default -1; int max() default -1;"));
		sources.add(annotation(INJECTION, "Coerce", ""));
		sources.add(annotation(INJECTION, "Surrogate", ""));
		sources.add(annotation(INJECTION, "Inject", "String[] method(); At[] at(); Slice[] slice() default {}; boolean cancellable() "
				+ "default false; org.spongepowered.asm.mixin.injection.callback.LocalCapture locals() default "
				+ "org.spongepowered.asm.mixin.injection.callback.LocalCapture.NO_CAPTURE; " + COUNTS));
		sources.add(annotation(INJECTION, "Redirect", "String[] method(); At at(); Slice slice() default @Slice; " + COUNTS));
		sources.add(annotation(INJECTION, "ModifyArg",
				"String[] method(); At at(); Slice slice() default @Slice; int index() default -1; " + COUNTS));
		sources.add(annotation(INJECTION, "ModifyArgs", "String[] method(); At at(); Slice slice() default @Slice; " + COUNTS));
		sources.add(annotation(INJECTION, "ModifyVariable", "String[] method(); At at(); Slice slice() default @Slice; "
				+ "int ordinal() default -1; int index() default -1; String[] name() default {}; boolean argsOnly() default false; " + COUNTS));
		sources.add(annotation(INJECTION, "ModifyConstant",
				"String[] method(); Constant[] constant() default {}; Slice[] slice() default {}; " + COUNTS));
		sources.add("package " + INJECTION + ".callback; public class CallbackInfo {}");
		sources.add("package " + INJECTION + ".callback; public class CallbackInfoReturnable<R> {}");
		sources.add("package " + INJECTION + ".callback; public enum LocalCapture { NO_CAPTURE, CAPTURE_FAILSOFT, CAPTURE_FAILHARD, PRINT }");
		sources.add("package " + INJECTION + ".invoke.arg; public class Args {}");
		sources.add(annotation(MIXIN + ".transformer.meta", "MixinMerged", ""));
		for (String injector : new String[] {"ModifyExpressionValue", "ModifyReturnValue", "ModifyReceiver"}) {
			sources.add(extras("injector", injector));
		}
		sources.add(extras("injector.v2", "WrapWithCondition"));
		sources.add(extras("injector", "WrapWithCondition"));
		sources.add(extras("injector.wrapoperation", "WrapOperation"));
		sources.add(annotation(EXTRAS + ".injector.wrapmethod", "WrapMethod", "String[] method(); " + COUNTS));
		sources.add("package " + EXTRAS + ".injector.wrapoperation; public interface Operation<R> { R call(Object... args); }");
		sources.add("package " + EXTRAS + ".sugar.ref; public interface LocalRef<T> { T get(); void set(T value); }");
		sources.add("package " + EXTRAS + ".sugar.ref; public interface LocalIntRef { int get(); void set(int value); }");
		sources.add(annotation(EXTRAS + ".sugar", "Local", "boolean argsOnly() default false; int ordinal() default -1; int index() default -1; "
				+ "String[] name() default {};"));
		return sources;
	}

	private static String extras(String pack, String name) {
		return annotation(EXTRAS + "." + pack, name,
				"String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); "
				+ "org.spongepowered.asm.mixin.injection.Slice[] slice() default {}; " + COUNTS);
	}

	private static String annotation(String pack, String name, String body) {
		return "package " + pack + "; public @interface " + name + " { " + body + " }";
	}
}
