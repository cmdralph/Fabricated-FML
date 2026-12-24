package io.github.cmdralph.fabricatedfml.core.patch;

import static io.github.cmdralph.fabricatedfml.core.patch.HookClashesTest.mod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinLevel;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

/** Which hooks stay out for what a mod's handlers find in the variables, or at the last return. */
class HookClashesLocalsTest {
	private static final String WORLD = "game/World";

	private static final Map<String, byte[]> GAME = without("two(I)V", "other", MixinFixture.classes("""
			package game;
			public class World {
				public void order() { int late = 1; step("here"); use(late); }
				public void after() { int first = 1; use(first); step("after"); }
				public int early(int key) { long value = key + 1; return (int) value; }
				public void start(int key) { use(key); }
				public int tail(int key) { step("tail"); return 1; }
				public int soon(int key) { step("soon"); return 1; }
				public void stored() { int first = 1; use(first); }
				public void block(boolean flag) {
					int inner = 1;
					if (flag) step("y");
					use(inner);
					if (flag) step("z");
					step("end");
				}
				public void texts() { String text = "a"; step(text); }
				public void touch(int key) { int stack = key + 1; if (key > 0) use(stack); step("end"); }
				public void twice() { step("a"); int late = 1; use(late); step("b"); }
				public int soft(int key) { if (key > 0) return 0; int value = key + 1; return value; }
				public void two(int key) { int other = key + 1; use(other); step("a"); String text = "b"; step(text); }
				public void step(String what) { }
				public void use(int what) { }
			}
			"""));

	private static final Map<String, byte[]> PLATFORM = without("two(I)V", "other", MixinFixture.classes("""
			package game;
			public class World {
				public void order() { step("here"); int late = 1; use(late); }
				public void after() { int first = 1; use(first); step("after"); int second = 2; use(second); }
				public int early(int key) { if (key < 0) return 0; long value = key + 1; return (int) value; }
				public void start(int key) { int extra = key + 1; use(extra); use(key); }
				public int tail(int key) { step("tail"); if (key != 5) return 1; return 2; }
				public int soon(int key) { if (key == 5) return 2; step("soon"); return 1; }
				public void stored() { int first = 1; use(first); int second = 2; use(second); }
				public void block(boolean flag) {
					{
						int inner = 1;
						if (flag) step("y");
						use(inner);
					}
					if (flag) step("z");
					step("end");
				}
				public void texts() { String text = "a"; step(text); int count = 1; use(count); step("more"); }
				public void touch(int key) { int stack = key + 1; if (key > 0) { int count = key; use(stack); use(count); } step("end"); }
				public void twice() { use(0); step("a"); int late = 1; use(late); step("b"); }
				public int soft(int key) { use(0); if (key > 0) return 0; int value = key + 1; return value; }
				public void two(int key) { use(0); int other = key + 1; use(other); step("a"); String text = "b"; step(text); }
				public void step(String what) { }
				public void use(int what) { }
			}
			"""));

	private static final List<String> HOOKED = List.of("order()V", "after()V", "early(I)I", "start(I)V", "tail(I)I", "soon(I)I", "stored()V",
			"block(Z)V", "texts()V", "touch(I)V", "twice()V", "soft(I)I", "two(I)V");

	private static final String LOCAL = "@com.llamalad7.mixinextras.sugar.Local";
	private static final String REF = "com.llamalad7.mixinextras.sugar.ref.";
	private static final String CAPTURE = "locals = org.spongepowered.asm.mixin.injection.callback.LocalCapture.CAPTURE_FAILHARD";

	/** The classes with a variable gone from a method's table, as a tool may leave it: Mixin makes an entry up for it. */
	private static Map<String, byte[]> without(String method, String variable, Map<String, byte[]> classes) {
		ClassNode node = TestRecipes.node(classes.get(WORLD));
		for (MethodNode one : node.methods) {
			if (method.equals(one.name + one.desc)) assertTrue(one.localVariables.removeIf(entry -> entry.name.equals(variable)));
		}
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		Map<String, byte[]> changed = new LinkedHashMap<>(classes);
		changed.put(WORLD, writer.toByteArray());
		return changed;
	}

	private static GamePatches patches() {
		byte[] file = TestRecipes.file(GAME.get(WORLD), PLATFORM.get(WORLD), HOOKED);
		String path = ClassRecipes.HOOKS + WORLD + ClassRecipes.SUFFIX;
		return new GamePatches(List.of(path), name -> name.equals(path) ? file : null, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	/** By method, the reason it stays the game's, for one handler. */
	private static Map<String, String> clashes(String handler) throws IOException {
		return clashes(mod("m", handler));
	}

	/** The same for a mod that Fabric Loader runs by Mixin's rules of before 0.10.0. */
	private static Map<String, String> clashesByOldRules(String handler) throws IOException {
		Installed mod = mod("m", handler);
		return clashes(new Installed(mod.name(), mod.mixinConfigs(), mod.tweaker(), mod.files(), MixinLevel.OLDEST));
	}

	private static Map<String, String> clashes(Installed mod) throws IOException {
		Map<String, String> clashes = new LinkedHashMap<>();
		for (HookClashes.Clash clash : HookClashes.find(List.of(mod), GAME::get, patches(), true)) {
			clashes.put(clash.method(), clash.reason());
		}
		return clashes;
	}

	private static String call() {
		return "@At(value = \"INVOKE\", target = \"Lgame/World;step(Ljava/lang/String;)V\")";
	}

	/** A handler into one method that takes the parameters written after its CallbackInfo. */
	private static String inject(String method, String at, String parameters) {
		return "@Inject(method = \"" + method + "\", at = " + at + ") private void h(CallbackInfo info, " + parameters + ") { }";
	}

	private static String capture(String method, String at, String parameters) {
		return "@Inject(method = \"" + method + "\", at = " + at + ", " + CAPTURE + ") private void h(CallbackInfo info, " + parameters + ") { }";
	}

	private static String modify(String method, String at, String chosen) {
		return "@ModifyVariable(method = \"" + method + "\", at = " + at + chosen + ") private int h(int value) { return value; }";
	}

	private static final Map<String, String> NONE = Map.of();

	private static Map<String, String> other(String method) {
		return Map.of(method, "another variable of the type it looks for would be in " + method);
	}

	private static Map<String, String> named(String method) {
		return Map.of(method, "a variable it takes by its name wouldn't be there in " + method);
	}

	@Test
	void aVariableThatIsNotThereYetWhereItIsTaken() throws IOException {
		String here = call();
		assertEquals(other("order()V"), clashes(inject("order", here, LOCAL + " int value")));
		assertEquals(other("order()V"), clashes(inject("order", here, LOCAL + "(index = 1) int value")));
		assertEquals(named("order()V"), clashes(inject("order", here, LOCAL + "(name = \"late\") int value")));
		assertEquals(other("order()V"), clashes(capture("order", here, "int late")));
		assertEquals(named("order()V"), clashes(modify("order", here, ", name = \"late\"")));
		assertEquals(other("order()V"), clashes(modify("order", here, ", index = 1")));
		assertEquals(NONE, clashes(inject("order", "@At(\"RETURN\")", LOCAL + " int value")));
		assertEquals(NONE, clashes(capture("order", "@At(\"RETURN\")", "int late")));
	}

	@Test
	void aVariableThatTheFramesNoLongerHave() throws IOException {
		assertEquals(other("block(Z)V"), clashes("@Inject(method = \"block\", at = @At(value = \"INVOKE\", "
				+ "target = \"Lgame/World;step(Ljava/lang/String;)V\", ordinal = 2)) private void h(CallbackInfo info, " + LOCAL + " int value) { }"));
	}

	@Test
	void aVariableThatComesLaterChangesNothingBefore() throws IOException {
		assertEquals(NONE, clashes(inject("after", call(), LOCAL + " int value")));
		assertEquals(NONE, clashes(inject("after", call(), LOCAL + "(ordinal = 0) int value")));
		assertEquals(NONE, clashes(capture("after", call(), "int first")));
		assertEquals(other("after()V"), clashes(inject("after", "@At(\"RETURN\")", LOCAL + " int value")));
	}

	@Test
	void aReturnThatThePlatformBringsIsAskedToo() throws IOException {
		String taking = "@Inject(method = \"early\", at = @At(\"%s\")) private void h(CallbackInfoReturnable<Integer> info, " + LOCAL
				+ " long value) { }";
		assertEquals(other("early(I)I"), clashes(taking.formatted("RETURN")));
		assertEquals(NONE, clashes(taking.formatted("TAIL")));
	}

	@Test
	void theStartOfAMethodHasOnlyItsArguments() throws IOException {
		assertEquals(NONE, clashes(modify("start", "@At(\"HEAD\")", "")));
		assertEquals(NONE, clashes(modify("start", "@At(\"HEAD\")", ", ordinal = 0")));
		assertEquals(NONE, clashes(inject("start", "@At(\"HEAD\")", LOCAL + " int value")));
		assertEquals(NONE, clashes(inject("start", "@At(\"RETURN\")", LOCAL + "(argsOnly = true) int value")));
		assertEquals(other("start(I)V"), clashes(inject("start", "@At(\"RETURN\")", LOCAL + " int value")));
	}

	/** Mixin passes over a place where it doesn't find the variable, and works at the others as before. */
	@Test
	void aVariableThatIsNotFoundAtOnlySomePlacesKeepsNothingOut() throws IOException {
		assertEquals(NONE, clashes(modify("twice", call(), ", name = \"late\"")));
	}

	@Test
	void aCaptureThatFailsSoftlyAtOneReturnKeepsNothingOut() throws IOException {
		assertEquals(NONE, clashes("@Inject(method = \"soft\", at = @At(\"RETURN\"), " + CAPTURE.replace("HARD", "SOFT")
				+ ") private void h(int key, CallbackInfoReturnable<Integer> info, int value) { }"));
	}

	/** In an entry Mixin makes up there may be another type than the one told here, so that it finds something there. */
	@Test
	void aPlaceWhereNothingIsFoundInAnEntryMadeUpMayNotChange() throws IOException {
		assertEquals(untold("two(I)V"), clashes(inject("two", call(), LOCAL + " String text")));
	}

	@Test
	void theLastReturnMayNotBecomeAnother() throws IOException {
		String at = "@Inject(method = \"%s\", at = @At(\"TAIL\")) private void h(CallbackInfoReturnable<Integer> info) { }";
		assertEquals(Map.of("tail(I)I", "it would pick other instructions of tail(I)I"), clashes(at.formatted("tail")));
		assertEquals(NONE, clashes(at.formatted("soon")));
	}

	@Test
	void theStoresOfTheVariableThatIsChangedAreCounted() throws IOException {
		assertEquals(NONE, clashes(modify("stored", "@At(\"STORE\")", ", ordinal = 0")));
		assertEquals(NONE, clashes(modify("stored", "@At(value = \"STORE\", ordinal = 0)", ", name = \"first\"")));
		assertEquals(NONE, clashes(modify("stored", "@At(\"LOAD\")", ", name = \"first\"")));
	}

	/** The handler works on plain Fabric, so that nothing is found says that what would be found can't be told. */
	@Test
	void whatIsNotFoundInTheGamesOwnCodeMayNotChange() throws IOException {
		assertEquals(untold("texts()V"), clashes(inject("texts", "@At(\"RETURN\")", LOCAL + " long value")));
		assertEquals(untold("after()V"), clashes(capture("after", "@At(\"RETURN\")", "String text")));
		assertEquals(untold("stored()V"), clashes("@ModifyVariable(method = \"stored\", at = @At(\"STORE\")) "
				+ "private String h(String value) { return value; }"));
		assertEquals(NONE, clashes(capture("step", "@At(\"RETURN\")", "String what, int missing")), "a method without a hook stays anyway");
	}

	private static Map<String, String> untold(String method) {
		return Map.of(method, "what it takes of " + method + " can't be told");
	}

	@Test
	void byOldRulesAHandlerThatTakesVariablesIsJudgedToo() throws IOException {
		List<String> taking = List.of(inject("touch", "@At(\"TAIL\")", LOCAL + "(name = \"stack\") int stack"),
				"@Inject(method = \"touch\", at = @At(\"TAIL\"), " + CAPTURE + ") private void h(int key, CallbackInfo info, int stack) { }",
				modify("touch", "@At(\"TAIL\")", ", name = \"stack\""), modify("touch", "@At(\"STORE\")", ", name = \"stack\""),
				modify("touch", "@At(\"LOAD\")", ", name = \"stack\""));
		for (String handler : taking) {
			assertEquals(NONE, clashes(handler), handler);
			assertEquals(NONE, clashesByOldRules(handler), handler);
		}
		assertEquals(other("order()V"), clashesByOldRules(inject("order", call(), LOCAL + " int value")));
		assertEquals(named("order()V"), clashesByOldRules(inject("order", call(), LOCAL + "(name = \"late\") int value")));
	}

	@Test
	void byOldRulesWhatTakesOnlyArgumentsIsAsBefore() throws IOException {
		assertEquals(NONE, clashesByOldRules(inject("touch", "@At(\"TAIL\")", LOCAL + "(argsOnly = true) int key")));
		assertEquals(NONE, clashesByOldRules(modify("touch", "@At(\"TAIL\")", ", argsOnly = true")));
		assertEquals(NONE, clashesByOldRules("@Inject(method = \"touch\", at = @At(\"TAIL\")) private void h(CallbackInfo info) { }"));
		assertEquals(NONE, clashesByOldRules(inject("step", "@At(\"TAIL\")", LOCAL + " String what")), "the method doesn't change");
	}

	@Test
	void aReferenceIsOfTheTypeItsSignatureSays() throws IOException {
		assertEquals(NONE, clashes(inject("texts", "@At(\"RETURN\")", LOCAL + " " + REF + "LocalRef<String> text")));
		assertEquals(other("texts()V"), clashes(inject("texts", "@At(\"RETURN\")", LOCAL + " " + REF + "LocalIntRef count")));
	}
}
