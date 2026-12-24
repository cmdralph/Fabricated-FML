package io.github.cmdralph.fabricatedfml.core.mixin;

import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertBroken;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertClean;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertWarning;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.config;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.run;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.source;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.thingMixin;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** Selectors against methods, counts, handler signatures and groups. */
class InjectorCheckTest {
	private static final String OPTIONAL = "{\"package\": \"mod\", \"mixins\": [\"M\"], \"injectors\": {\"defaultRequire\": 1}}";
	private static final String HEAD = "at = @At(\"HEAD\")";

	private static String inject(String method, String handler) {
		return "@Inject(method = \"" + method + "\", " + HEAD + ") " + handler;
	}

	@Test
	void anInjectorWithoutItsTargetMethodFailsWhereRequired() {
		String members = inject("gone", "private void on(CallbackInfo info) {}");
		assertBroken(run(members), "finds no method gone");
		MixinFixture fixture = MixinFixture.of(thingMixin(members));
		assertWarning(fixture.check(OPTIONAL), "finds no method gone");
		assertWarning(fixture.check("{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\"]}"), "finds no method gone");
	}

	@Test
	void anInjectionCountNotMetIsFatalEvenInAnOptionalConfig() {
		MixinFixture fixture = MixinFixture.of(thingMixin(
				"@Inject(method = \"tick()V\", at = @At(value = \"INVOKE\", target = \"Lgame/Thing;gone()V\")) "
						+ "private void on(CallbackInfo info) {}"));
		assertBroken(fixture.check(OPTIONAL), "needs 1 injections (require) but finds 0");
	}

	@Test
	void requireComesFromTheAnnotationThenTheConfigAndExpectNeverFails() {
		String at = "at = @At(value = \"INVOKE\", target = \"Lgame/Thing;log(Ljava/lang/String;)V\")";
		String handler = ") private void on(CallbackInfo info) {}";
		assertClean(run("@Inject(method = \"tick()V\", require = 2, expect = 9, " + at + handler));
		assertBroken(run("@Inject(method = \"tick()V\", require = 3, " + at + handler), "needs 3 injections");
		String gone = "@Inject(method = \"tick()V\", at = @At(value = \"INVOKE\", target = \"gone\")" + handler;
		assertWarning(MixinFixture.of(thingMixin(gone)).check("{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\"]}"),
				"finds nothing to inject into");
		assertWarning(run("@Inject(method = \"tick()V\", require = 0, at = @At(value = \"INVOKE\", target = \"gone\")" + handler),
				"finds nothing to inject into");
	}

	@Test
	void allowLimitsTheNumberOfInjections() {
		String at = "at = @At(value = \"INVOKE\", target = \"log\")) private void on(CallbackInfo info) {}";
		assertClean(run("@Inject(method = \"tick()V\", allow = 2, " + at));
		assertBroken(run("@Inject(method = \"tick()V\", allow = 1, " + at), "allows 1 injections (allow) but finds 2");
	}

	@Test
	void pointsPickingOneInstructionMakeOneInjection() {
		String at = "@At(value = \"INVOKE\", target = \"helper\")";
		String members = "@Inject(method = \"tick()V\", require = %d, at = {" + at + ", " + at + "}) private void on(CallbackInfo info) {}";
		assertClean(run(members.formatted(1)));
		assertBroken(run(members.formatted(2)), "needs 2 injections (require) but finds 1");
	}

	@Test
	void aSelectorWithoutADescriptorTakesTheFirstOverload() {
		assertClean(run(inject("tick", "private void on(CallbackInfo info) {}")));
		assertBroken(run(inject("tick", "private void on(int times, CallbackInfo info) {}")), "doesn't fit tick()V");
		assertClean(run(inject("tick(I)V", "private void on(int times, CallbackInfo info) {}")));
		assertClean(run(inject("Lgame/Thing;tick(I)V", "private void on(int times, CallbackInfo info) {}")));
		assertBroken(run(inject("Lgame/Base;tick()V", "private void on(CallbackInfo info) {}")), "finds no method");
	}

	@Test
	void aNameThatDiffersInCaseIsAnotherMethod() {
		assertBroken(run(inject("Tick", "private void on(CallbackInfo info) {}")), "finds no method Tick");
	}

	@Test
	void quantifiersTakeMoreMethodsAndMayAskForSome() {
		String handler = "private void on(CallbackInfo info) {}";
		assertClean(run("@Inject(method = \"tick*\", require = 2, " + HEAD + ") " + handler));
		assertClean(run("@Inject(method = \"tick{2}\", require = 2, " + HEAD + ") " + handler));
		assertBroken(run("@Inject(method = \"tick{1}\", require = 2, " + HEAD + ") " + handler), "needs 2 injections");
		assertBroken(run(inject("tick{3}", handler)), "needs 3 methods");
		assertBroken(run(inject("gone+", handler)), "needs 1 methods");
	}

	@Test
	void regularExpressionSelectorsAreRunAndBounded() {
		assertClean(run(inject("/^ti/ desc=/\\\\(\\\\)V/", "private void on(CallbackInfo info) {}")));
		assertBroken(run(inject("/^gone/", "private void on(CallbackInfo info) {}")), "finds no method");
		// A pattern that backtracks without end is given up on.
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> assertWarning(
				run(inject("/(.*.*.*.*.*.*.*.*.*.*)*gone$/", "private void on(CallbackInfo info) {}")), "too much"));
	}

	@Test
	void anInjectCallbackMatchesTheWholeSignatureOrNoneOfIt() {
		assertClean(run("@Inject(method = \"helper\", " + HEAD + ") private void on(int amount, CallbackInfo info) {}"));
		assertClean(run("@Inject(method = \"size\", " + HEAD + ") private void on(CallbackInfoReturnable<Integer> info) {}"));
		assertBroken(run("@Inject(method = \"size\", " + HEAD + ") private void on(CallbackInfo info) {}"), "doesn't fit size()I");
		assertBroken(run(inject("tick()V", "private void on(CallbackInfoReturnable<Integer> info) {}")), "doesn't fit");
		assertBroken(run(inject("helper", "private void on(long amount, CallbackInfo info) {}")), "doesn't fit");
		assertBroken(run(inject("tick()V", "private int on(CallbackInfo info) { return 0; }")), "doesn't fit");
		assertClean(run("@Inject(method = \"log\", " + HEAD + ") private void on(@Coerce Object message, CallbackInfo info) {}"));
		assertBroken(run(inject("log", "private void on(Object message, CallbackInfo info) {}")), "doesn't fit");
	}

	@Test
	void capturedLocalsAndSugarFollowTheCallback() {
		String locals = "locals = LocalCapture.CAPTURE_FAILSOFT, ";
		assertClean(run("@Inject(method = \"helper\", " + locals + "at = @At(\"TAIL\")) "
				+ "private void on(int amount, CallbackInfo info, int doubled) {}"));
		assertWarning(run("@Inject(method = \"helper\", " + locals + HEAD + ") private void on(long wrong, CallbackInfo info) {}"),
				"captures locals");
		assertClean(run("@Inject(method = \"helper\", at = @At(\"TAIL\")) "
				+ "private void on(int amount, CallbackInfo info, @Local int doubled) {}"));
		assertBroken(run("@Inject(method = \"helper\", at = @At(\"TAIL\")) "
				+ "private void on(int amount, CallbackInfo info, int doubled) {}"), "doesn't fit");
	}

	@Test
	void injectSkipsAMethodItsHandlerDoesNotFitWhereItNamesSeveral() {
		String members = "@Inject(method = \"tick*\", require = %d, " + HEAD + ") private void on(int times, CallbackInfo info) {}";
		assertClean(run(members.formatted(1)));
		assertBroken(run(members.formatted(2)), "needs 2 injections (require) but finds 1");
	}

	@Test
	void aHandlerThatIsNotStaticCannotGoIntoAStaticMethodNorBeforeSuper() {
		String handler = "private void on(int code, CallbackInfoReturnable<String> info) {}";
		assertBroken(run(inject("describe", handler)), "is not static but describe is");
		assertClean(run(inject("describe", "private static void on(int code, CallbackInfoReturnable<String> info) {}")));
		assertBroken(run(inject("<init>", "private void on(CallbackInfo info) {}")), "before this() or super()");
		assertClean(run(inject("<init>", "private static void on(CallbackInfo info) {}")));
		assertClean(run("@Inject(method = \"<init>\", at = @At(\"TAIL\")) private void on(CallbackInfo info) {}"));
	}

	/** Checks an injector into overloads of which the first is static and the last was merged in by another mixin. */
	private static MixinChecker.Result overloads(String injector) {
		return MixinFixture.of("""
				package game;
				public class Overloads {
					public static void tick(int times) { }
					public void tick() { }
					public void tick(long time) { }
					@org.spongepowered.asm.mixin.transformer.meta.MixinMerged
					public void tick(float part) { }
				}
				""", source("@Mixin(Overloads.class)\nabstract class M {\n" + injector + "\n}\n")).check(config("M"));
	}

	@Test
	void aSelectorTakingSeveralLeavesOutStaticMethodsForAHandlerThatIsNotStatic() {
		String members = "@Inject(method = \"%s\", require = %d, " + HEAD + ") private void on(CallbackInfo info) {}";
		for (String several : new String[] {"tick*", "tick+", "tick{2}", "/^tick$/"}) {
			assertClean(overloads(members.formatted(several, 2)));
		}
		// The methods left out are not counted.
		assertBroken(overloads(members.formatted("tick*", 3)), "needs 3 injections (require) but finds 2");
		// A selector of one method takes a static one all the same.
		assertBroken(overloads(members.formatted("tick(I)V", 1)), "is not static but tick is");
		assertBroken(overloads(members.formatted("tick", 1)), "is not static but tick is");
		assertBroken(overloads(members.formatted("tick{1}", 1)), "is not static but tick is");
		assertBroken(run(inject("describe+", "private void on(CallbackInfoReturnable<String> info) {}")), "needs 1 methods");
	}

	@Test
	void aSelectorTakingSeveralLeavesOutMergedMethodsForAnyHandler() {
		String members = "@Inject(method = \"tick*\", require = %d, " + HEAD + ") private static void on(CallbackInfo info) {}";
		assertClean(overloads(members.formatted(3)));
		assertBroken(overloads(members.formatted(4)), "needs 4 injections (require) but finds 3");
	}

	@Test
	void aCancellableInjectIntoAConstructorFails() {
		String members = "@Inject(method = \"<init>\", cancellable = %s, at = @At(\"TAIL\")) private %s void on(CallbackInfo info) {}";
		assertBroken(run(members.formatted(true, "")), "cancellable");
		assertBroken(run(members.formatted(true, "static")), "cancellable");
		assertClean(run(members.formatted(false, "")));
		assertClean(run("@Inject(method = \"tick()V\", cancellable = true, " + HEAD + ") private void on(CallbackInfo info) {}"));
		// Mixin only refuses it where there is something to inject into.
		assertWarning(run("@Inject(method = \"<init>\", cancellable = true, require = 0, "
				+ "at = @At(value = \"INVOKE\", target = \"gone\")) private void on(CallbackInfo info) {}"), "finds nothing to inject into");
		String optional = members.formatted(true, "");
		assertWarning(MixinFixture.of(thingMixin(optional)).check(OPTIONAL), "cancellable");
		assertWarning(run("@Dynamic " + optional), "cancellable");
	}

	private static final String AFTER_MARK = "slice = @Slice(id = \"after\", from = @At(value = \"INVOKE\", target = \"mark\"))";

	/** Checks an injector into methods that touch a field before and after a call of {@code mark()}. */
	private static MixinChecker.Result sliced(String injector) {
		return MixinFixture.of("""
				package game;
				public class Marked {
					int value;
					int seen;
					void mark() { }
					void written() { value = 1; mark(); seen = value; }
					void reread() { seen = value; mark(); seen = value; }
					void passed() { take(1); mark(); take(2); }
					void take(int number) { }
				}
				""", source("@Mixin(Marked.class)\nabstract class M {\n" + injector + "\n}\n")).check(config("M"));
	}

	@Test
	void anInjectorWithoutSliceIdsIsBoundedByItsSliceWhateverEitherIsCalled() {
		String read = "@Redirect(method = \"written\", " + AFTER_MARK + ", at = @At(value = \"FIELD\", target = \"value\"%s)) "
				+ "private int on(Marked self) { return 0; }";
		assertClean(sliced(read.formatted("")));
		assertClean(sliced(read.formatted(", slice = \"other\"")));
		String twice = "@Redirect(method = \"reread\", require = 2, " + AFTER_MARK
				+ ", at = @At(value = \"FIELD\", target = \"value\")) private int on(Marked self) { return 0; }";
		assertBroken(sliced(twice), "needs 2 injections (require) but finds 1");
		String call = "at = @At(value = \"INVOKE\", target = \"take\")) ";
		assertBroken(sliced("@ModifyArg(method = \"passed\", require = 2, " + AFTER_MARK + ", " + call
				+ "private int on(int number) { return number; }"), "finds 1");
		assertBroken(sliced("@ModifyArgs(method = \"passed\", require = 2, " + AFTER_MARK + ", " + call
				+ "private void on(Args args) {}"), "finds 1");
		assertBroken(sliced("@ModifyVariable(method = \"written\", require = 2, " + AFTER_MARK
				+ ", at = @At(\"RETURN\"), argsOnly = false) private int on(int number) { return number; }"), "finds 1");
	}

	@Test
	void anInjectorFindsNothingWhereItsSliceHasLostItsEnd() {
		String change = "@ModifyVariable(method = \"take\", require = 1, slice = @Slice(from = @At(value = \"FIELD\", target = \"seen\"), "
				+ "to = @At(value = \"INVOKE\", target = \"%s\")), at = @At(\"LOAD\"), argsOnly = true) "
				+ "private int on(int number) { return number; }";
		String marked = """
				package game;
				public class Marked {
					int seen;
					void mark() { }
					void take(int number) { seen = 1; if (number > 1) mark(); }
				}
				""";
		assertClean(MixinFixture.of(marked, source("@Mixin(Marked.class)\nabstract class M {\n" + change.formatted("mark") + "\n}\n"))
				.check(config("M")));
		assertBroken(MixinFixture.of(marked, source("@Mixin(Marked.class)\nabstract class M {\n" + change.formatted("gone") + "\n}\n"))
				.check(config("M")), "needs 1 injections (require) but finds 0");
	}

	@Test
	void anInjectorWhoseSliceMixinRefusesIsBroken() {
		assertBroken(sliced("@Inject(method = \"written\", at = @At(\"RETURN\"), slice = @Slice(from = @At(\"TAIL\"), "
				+ "to = @At(value = \"INVOKE\", target = \"mark\"))) private void on(CallbackInfo info) {}"), "a slice ends before it starts");
	}

	@Test
	void anInjectorWithSliceIdsIsBoundedOnlyByTheSliceItsPointNames() {
		String point = "at = @At(value = \"FIELD\", target = \"value\"%s)) ";
		for (String injector : new String[] {
				"@Inject(method = \"reread\", require = 2, " + AFTER_MARK + ", " + point + "private void on(CallbackInfo info) {}",
				"@ModifyExpressionValue(method = \"reread\", require = 2, " + AFTER_MARK + ", " + point
						+ "private int on(int value) { return value; }"}) {
			assertClean(sliced(injector.formatted("")));
			assertBroken(sliced(injector.formatted(", slice = \"after\"")), "needs 2 injections (require) but finds 1");
		}
	}

	private static String redirect(String point, String handler) {
		return "@Redirect(method = \"tick()V\", " + point + ") " + handler;
	}

	@Test
	void aRedirectTakesTheReceiverAndArgumentsAndReturnsTheResult() {
		String at = "at = @At(value = \"INVOKE\", target = \"Lgame/Thing;log(Ljava/lang/String;)V\", ordinal = 0)";
		assertClean(run(redirect(at, "private void on(Thing self, String message) {}")));
		assertClean(run(redirect(at, "private void on(M self, String message) {}")));
		assertClean(run("@Redirect(method = \"tick(I)V\", at = @At(value = \"INVOKE\", target = \"Lgame/Thing;tick()V\")) "
				+ "private void on(Thing self, int times) {}"));
		assertBroken(run(redirect(at, "private void on(String message) {}")), "handler should be (Lgame/Thing;Ljava/lang/String;)V");
		assertBroken(run(redirect(at, "private int on(Thing self, String message) { return 0; }")), "handler should be");
		assertBroken(run(redirect(at, "private static void on(Thing self, String message) {}")
				.replace("tick()V", "describe")), "needs 1 injections");
	}

	@Test
	void theReceiverOfASuperCallIsNotJudged() {
		MixinFixture fixture = MixinFixture.of("""
				package game;
				public class Child extends Base {
					@Override protected void reset() { super.reset(); }
				}
				""", source("""
				@Mixin(Child.class)
				abstract class M {
					@Redirect(method = "reset", at = @At(value = "INVOKE", target = "reset"))
					private void on(Child self) {}
				}
				"""));
		assertClean(fixture.check(config("M")));
	}

	@Test
	void aHostileNumberOfPointsEndsAsAWarning() {
		String points = "@At(value = \"INVOKE\", target = \"tick\"), ".repeat(6_000);
		String body = "tick(); ".repeat(5_000);
		MixinFixture fixture = MixinFixture.of("package game; public class Big { void tick() {} void run() { " + body + "} }",
				source("@Mixin(targets = \"game.Big\")\nclass M { @Inject(method = \"run\", at = {" + points + "}) "
						+ "private void on(CallbackInfo info) {} }"));
		assertTimeoutPreemptively(Duration.ofSeconds(60), () -> assertWarning(fixture.check(config("M")), "too much"));
	}

	@Test
	void aRedirectOfAFieldAccessOrAConstructionHasItsShape() {
		String get = "at = @At(value = \"FIELD\", target = \"Lgame/Thing;count:I\")";
		assertClean(run(redirect(get, "private int on(Thing self) { return 0; }")));
		assertBroken(run(redirect(get, "private int on() { return 0; }")), "handler should be (Lgame/Thing;)I");
		String put = "at = @At(value = \"FIELD\", target = \"Lgame/Thing;total:I\", opcode = 179)";
		assertClean(run("@Redirect(method = \"helper\", " + put + ") private void on(int value) {}"));
		assertBroken(run("@Redirect(method = \"helper\", " + put + ") private void on() {}"), "handler should be (I)V");
		String made = "@Redirect(method = \"stir\", at = @At(value = \"NEW\", target = \"java/lang/StringBuilder\")) ";
		assertClean(run(made + "private StringBuilder on(String text) { return null; }"));
		assertBroken(run(made + "private StringBuilder on() { return null; }"), "handler should be (Ljava/lang/String;)");
	}

	@Test
	void modifyArgFindsItsArgumentByTypeOrIndex() {
		String at = "@ModifyArg(method = \"stir\", at = @At(value = \"INVOKE\", target = \"mix\")%s) ";
		assertClean(run(at.formatted("") + "private long on(long third) { return third; }"));
		assertClean(run(at.formatted(", index = 1") + "private int on(int second) { return second; }"));
		assertClean(run(at.formatted(", index = 1") + "private int on(int first, int second, long third) { return second; }"));
		assertBroken(run(at.formatted("") + "private int on(int second) { return second; }"), "more than one argument of type int");
		assertBroken(run(at.formatted("") + "private String on(String text) { return text; }"), "no argument of type java.lang.String");
		assertBroken(run(at.formatted(", index = 2") + "private int on(int value) { return value; }"), "argument 2");
		assertBroken(run(at.formatted(", index = 7") + "private int on(int value) { return value; }"), "no argument 7");
		assertBroken(run(at.formatted(", index = 1") + "private int on(long value) { return 0; }"), "should take int");
		assertBroken(run("@ModifyArg(method = \"tick(I)V\", at = @At(value = \"INVOKE\", target = \"tick\")) "
				+ "private int on(int value) { return value; }"), "takes no arguments");
	}

	@Test
	void modifyArgsTakesArgs() {
		String at = "@ModifyArgs(method = \"stir\", at = @At(value = \"INVOKE\", target = \"mix\")) ";
		assertClean(run(at + "private void on(Args args) {}"));
		assertBroken(run(at + "private void on(int value) {}"), "handler should be");
	}

	@Test
	void modifyVariableReturnsWhatItTakesAndItsMisfitIsNotCertain() {
		String at = "@ModifyVariable(method = \"helper\", at = @At(\"HEAD\"), argsOnly = true) ";
		assertClean(run(at + "private int on(int amount) { return amount; }"));
		assertWarning(run(at + "private long on(int amount) { return 0; }"), "only found while applying");
		assertWarning(run(at + "private void on(int amount) {}"), "returns nothing");
		assertBroken(run("@ModifyVariable(method = \"tick()V\", at = @At(\"STORE\")) private int on(int value) { return value; }"),
				"needs 1 injections");
	}

	@Test
	void modifyConstantTakesTheConstantItAsksFor() {
		String at = "@ModifyConstant(method = \"size\", constant = @Constant(intValue = %d)) ";
		assertClean(run(at.formatted(5) + "private int on(int value) { return value; }"));
		assertBroken(run(at.formatted(6) + "private int on(int value) { return value; }"), "needs 1 injections");
		assertBroken(run(at.formatted(5) + "private long on(long value) { return value; }"), "handler should be (I)I");
		assertClean(run(at.formatted(5) + "private boolean on(boolean value) { return value; }"));
		assertClean(run("@ModifyConstant(method = \"tick()V\", constant = @Constant(stringValue = \"tock\")) "
				+ "private String on(String value) { return value; }"));
	}

	@Test
	void wrapOperationTakesTheOperationAfterTheArguments() {
		String at = "@WrapOperation(method = \"helper\", at = @At(value = \"FIELD\", target = \"total\")) ";
		assertClean(run(at + "private void on(int value, Operation<Void> original) {}"));
		assertBroken(run(at + "private void on(int value) {}"), "handler should be");
		String call = "@WrapOperation(method = \"tick(I)V\", at = @At(value = \"INVOKE\", target = \"Lgame/Thing;tick()V\")) ";
		assertClean(run(call + "private void on(Thing self, Operation<Void> original, int times) {}"));
		assertBroken(run(call + "private void on(Operation<Void> original) {}"), "handler should be");
	}

	@Test
	void wrapMethodTakesTheMethodsParametersAndAnOperation() {
		String at = "@WrapMethod(method = \"helper\") ";
		assertClean(run(at + "private void on(int amount, Operation<Void> original) {}"));
		assertBroken(run(at + "private void on(Operation<Void> original) {}"), "handler should be");
		assertBroken(run(at + "private int on(int amount, Operation<Void> original) { return 0; }"), "handler should be");
		assertBroken(run("@WrapMethod(method = \"<init>\") private void on(Operation<Void> original) {}"), "can't be wrapped");
		assertBroken(run("@WrapMethod(method = \"gone\") private void on(Operation<Void> original) {}"), "finds no method");
	}

	@Test
	void modifyExpressionValueTakesTheExpressionsType() {
		String at = "@ModifyExpressionValue(method = \"size\", at = @At(value = \"FIELD\", target = \"count\")) ";
		assertClean(run(at + "private int on(int value) { return value; }"));
		assertBroken(run(at + "private long on(long value) { return value; }"), "handler should be (I)I");
		assertBroken(run("@ModifyExpressionValue(method = \"tick()V\", at = @At(value = \"INVOKE\", target = \"log\")) "
				+ "private int on(int value) { return value; }"), "returns nothing");
	}

	@Test
	void modifyReturnValueGoesAtReturnsOfAValue() {
		String at = "@ModifyReturnValue(method = \"size\", at = @At(\"RETURN\")) ";
		assertClean(run(at + "private int on(int value) { return value; }"));
		assertBroken(run(at + "private String on(String value) { return value; }"), "handler should be (I)I");
		assertBroken(run("@ModifyReturnValue(method = \"size\", at = @At(\"HEAD\")) private int on(int value) { return value; }"),
				"not a return");
		assertBroken(run("@ModifyReturnValue(method = \"tick()V\", at = @At(\"RETURN\")) private int on(int value) { return value; }"),
				"returns nothing");
	}

	@Test
	void wrapWithConditionGoesAroundWhatGivesNoValue() {
		String at = "@WrapWithCondition(method = \"tick()V\", at = @At(value = \"INVOKE\", target = \"log\")) ";
		assertClean(run(at + "private boolean on(Thing self, String message) { return true; }"));
		assertBroken(run(at + "private void on(Thing self, String message) {}"), "handler should be");
		assertBroken(run("@WrapWithCondition(method = \"tick()V\", at = @At(value = \"FIELD\", target = \"count\")) "
				+ "private boolean on(Thing self) { return true; }"), "can't be skipped");
	}

	@Test
	void theOlderWrapWithConditionIsJudgedAlike() {
		String at = "@com.llamalad7.mixinextras.injector.WrapWithCondition(method = \"tick()V\", "
				+ "at = @At(value = \"INVOKE\", target = \"log\")) ";
		assertClean(run(at + "private boolean on(Thing self, String message) { return true; }"));
		assertBroken(run(at + "private boolean on(String message) { return true; }"), "handler should be");
	}

	@Test
	void modifyReceiverTakesTheReceiverAndTheArguments() {
		String at = "@ModifyReceiver(method = \"tick()V\", at = @At(value = \"INVOKE\", target = \"log\")) ";
		assertClean(run(at + "private Thing on(Thing self, String message) { return self; }"));
		assertBroken(run(at + "private Thing on(Thing self) { return self; }"), "handler should be");
	}

	@Test
	void aSurrogateLeavesAMisfitOpen() {
		String handler = inject("tick()V", "private void on(int wrong, CallbackInfo info) {}");
		assertBroken(run(handler), "doesn't fit");
		assertWarning(run(handler + " @Surrogate private void on(CallbackInfo info) {}"), "@Surrogate");
	}

	@Test
	void anExpressionPointAndACustomOneAreNotJudged() {
		assertClean(run("@ModifyExpressionValue(method = \"size\", at = @At(\"MIXINEXTRAS:EXPRESSION\")) "
				+ "private boolean on(boolean value) { return value; }"));
		assertClean(run("@Inject(method = \"size\", at = @At(\"mod.Point\")) private void on(CallbackInfo info) {}"));
	}

	@Test
	void aGroupNeedsOneOfItsHandlersToApply() {
		String grouped = "@Group(name = \"g\", min = 1, max = %d) @Inject(method = \"%s\", " + HEAD + ") "
				+ "private void %s(CallbackInfo info) {}\n";
		assertWarning(run(grouped.formatted(1, "tick()V", "one") + grouped.formatted(1, "gone", "two")), "finds no method gone");
		assertBroken(run(grouped.formatted(1, "gone", "one") + grouped.formatted(1, "missing", "two")),
				"group g needs 1 injections but its handlers make 0");
		assertBroken(run(grouped.formatted(1, "tick()V", "one") + grouped.formatted(1, "stir", "two")), "allows 1 injections");
		// A member that can't be judged leaves the group unjudged.
		MixinChecker.Result unjudged = run(grouped.formatted(1, "gone", "one") + grouped.formatted(1, "tick()V->lambda", "two"));
		assertWarning(unjudged, "finds no method gone");
		assertEquals(1, unjudged.problems().size(), unjudged.problems().toString());
	}

	@Test
	void aDynamicHandlersFailureIsNotCertain() {
		assertWarning(run("@Dynamic " + inject("gone", "private void on(CallbackInfo info) {}")), "@Dynamic");
	}

	@Test
	void aMethodTheWorldsAdditionsGiveTheTargetIsNotJudged() {
		MixinFixture fixture = MixinFixture.of(thingMixin(inject("added", "private void on(CallbackInfo info) {}")));
		ClassIndex world = new ClassIndex(fixture::bytes, new ClassTweaks(), Map.of(MixinFixture.THING, List.of("added()V")));
		MixinChecker checker = new MixinChecker(world, fixture::bytes, name -> false, true);
		assertWarning(checker.check("mod.mixins.json", config("M").getBytes(StandardCharsets.UTF_8), name -> null), "a mixin adds it");
	}

	@Test
	void aMethodAMixinOfTheModAddsIsNotJudged() {
		MixinFixture fixture = MixinFixture.of(source("@Mixin(Thing.class)\nclass Adds { @Unique public void added() {} }"),
				source("@Mixin(Thing.class)\nclass Hooks { " + inject("added", "private void on(CallbackInfo info) {}") + " }"));
		assertWarning(fixture.check(config("Adds", "Hooks")), "mod's mixins adds it");
		assertBroken(fixture.check(config("Hooks")), "finds no method added");
		assertWarning(run(inject("other$method", "private void on(CallbackInfo info) {}")), "suggests another mixin");
	}
}
