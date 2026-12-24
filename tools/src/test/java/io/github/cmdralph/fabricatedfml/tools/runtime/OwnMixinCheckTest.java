package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OwnMixinCheckTest {
	private static final String ON_WORLD = " into net.minecraft.World, client and server: ";
	private static final String SECOND_STEP = """
			@Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/World;step(Ljava/lang/String;)V", ordinal = 1))
			private void ffml$second(CallbackInfo info) { }
			""";

	@TempDir
	private Path folder;

	private OwnMixinGame game() {
		return new OwnMixinGame(folder);
	}

	/** Each fault starts with the mixin, and says what is named in it. */
	private static void assertFaults(OwnMixinCheck.Result result, List<List<String>> expected) {
		assertEquals(expected.size(), result.faults().size(), result.faults().toString());
		for (int i = 0; i < expected.size(); i++) {
			String fault = result.faults().get(i);
			assertTrue(fault.startsWith(expected.get(i).get(0)), fault);
			for (String part : expected.get(i).subList(1, expected.get(i).size())) assertTrue(fault.contains(part), fault);
		}
	}

	private static String mixin(String body) {
		return "@Mixin(World.class) abstract class " + body;
	}

	@Test
	void passesWhatIsThere() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Fitting", mixin("""
				Fitting {
					@Shadow private int count;
					@Shadow private static int total;
					@Shadow public static int added;
					@Shadow public abstract void step(String what);
					@Inject(method = "tick", at = @At("HEAD"))
					private void ffml$head(CallbackInfo info) { }
					@Inject(method = "travel", at = @At(value = "INVOKE", target = "Lnet/minecraft/World;step(Ljava/lang/String;)V", ordinal = 1))
					private void ffml$from(CallbackInfo info, @Local String from, @Local(argsOnly = true) boolean far) { }
					@Inject(method = "gone", at = @At("HEAD"), require = 0)
					private void ffml$optional(CallbackInfo info) { }
				}
				""")).mixin("Reaching", """
				@Mixin(World.class)
				interface Reaching {
					@Accessor int getCount();
					@Invoker("step") void ffml$step(String what);
				}
				""").check();
		assertEquals(List.of(), result.faults());
		assertEquals(List.of(), result.unchecked());
	}

	/** As a field that the platform's patch adds and the build leaves out, and one that only a superclass has. */
	@Test
	void namesShadowedMembersThatAreNotThere() throws Exception {
		OwnMixinCheck.Result result = game().mixin("LeftOut", mixin("LeftOut { @Shadow public static int leftOut; }"))
				.mixin("OfTheSuperclass", mixin("OfTheSuperclass { @Shadow protected int inherited; }"))
				.mixin("Static", mixin("Static { @Shadow private int total; }"))
				.mixin("Method", mixin("Method { @Shadow public abstract void step(int what); }")).check();
		assertFaults(result, List.of(List.of("m.LeftOut" + ON_WORLD, "leftOut"), List.of("m.Method" + ON_WORLD, "step"),
				List.of("m.OfTheSuperclass" + ON_WORLD, "inherited"), List.of("m.Static" + ON_WORLD, "total")));
	}

	@Test
	void namesAccessorsAndInvokersOfNothing() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Reaching", """
				@Mixin(World.class)
				interface Reaching {
					@Accessor("lost") int ffml$lost();
					@Invoker("jump") void ffml$jump();
				}
				""").check();
		assertFaults(result, List.of(List.of("m.Reaching" + ON_WORLD, "jump"), List.of("m.Reaching" + ON_WORLD, "lost")));
	}

	@Test
	void namesInjectorsWhoseMethodOrPointIsGone() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Gone", mixin("""
				Gone {
					@Inject(method = "gone", at = @At("HEAD"))
					private void ffml$gone(CallbackInfo info) { }
				}
				""")).mixin("Uncalled", mixin("""
				Uncalled {
					@Inject(method = "step", at = @At(value = "INVOKE", target = "Lnet/minecraft/World;tick()V"))
					private void ffml$uncalled(CallbackInfo info) { }
				}
				""")).check();
		assertFaults(result, List.of(List.of("m.Gone" + ON_WORLD, "ffml$gone"), List.of("m.Uncalled" + ON_WORLD, "ffml$uncalled")));
	}

	/** The second call is the hook's, which is only there where an installed mod needs it. */
	@Test
	void saysWhichHooksAFaultNeeds() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Second", mixin("Second {" + SECOND_STEP + "}")).check();
		assertFaults(result, List.of(List.of("m.Second" + ON_WORLD, "ffml$second", " [where the hook of tick()V is left out]")));
	}

	@Test
	void saysWhereAHookIsInTheWay() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Only", mixin("""
				Only {
					@Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/World;step(Ljava/lang/String;)V"), allow = 1)
					private void ffml$only(CallbackInfo info) { }
				}
				""")).check();
		assertFaults(result, List.of(List.of("m.Only" + ON_WORLD, "ffml$only", " [with the hook of tick()V]")));
	}

	/** A config of a seam that has the hook never finds it left out. */
	@Test
	void takesTheHooksOfTheMixinsSeamAsCertain() throws Exception {
		OwnMixinCheck.Result result = game().mixin("seam.mixins.json", "Second", mixin("Second {" + SECOND_STEP + "}")).check();
		assertEquals(List.of(), result.faults());
	}

	/** The frames of a class without variable tables no longer hold a variable past its block. */
	@Test
	void namesLocalVariablesThatAreNotThere() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Late", mixin("""
				Late {
					@Inject(method = "travel", at = @At(value = "FIELD", target = "Lnet/minecraft/World;count:I", shift = At.Shift.AFTER))
					private void ffml$late(CallbackInfo info, @Local String from) { }
				}
				""")).mixin("Argument", mixin("""
				Argument {
					@Inject(method = "travel", at = @At("HEAD"))
					private void ffml$argument(CallbackInfo info, @Local(argsOnly = true) String none) { }
				}
				""")).check();
		assertFaults(result, List.of(List.of("m.Argument" + ON_WORLD, "argument", "ffml$argument"),
				List.of("m.Late" + ON_WORLD, "@Local String (parameter 2) of ffml$late")));
	}

	/** Of the methods an injector names, only those it finds its instructions in have to have what it takes. */
	@Test
	void asksForLocalsOnlyWhereTheInjectorFindsItsPoint() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Several", mixin("""
				Several {
					@Inject(method = {"tick", "travel"}, at = @At(value = "FIELD", target = "Lnet/minecraft/World;count:I"), require = 1)
					private void ffml$several(CallbackInfo info, @Local(argsOnly = true) boolean far) { }
				}
				""")).check();
		assertEquals(List.of(), result.faults());
	}

	@Test
	void listsWhatItCannotTellAsUnchecked() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Referred", mixin("""
				Referred {
					@Inject(method = "travel", at = @At("HEAD"))
					private void ffml$referred(CallbackInfo info, @Local(argsOnly = true) com.llamalad7.mixinextras.sugar.ref.LocalRef<String> ways) { }
				}
				""")).mixin("Elsewhere", "@Mixin(targets = \"other.lib.Thing\") abstract class Elsewhere { }")
				.mixin("Optional", "@Pseudo @Mixin(targets = \"net.minecraft.Maybe\") abstract class Optional { }").check();
		assertEquals(List.of(), result.faults());
		assertEquals(3, result.unchecked().size(), result.unchecked().toString());
		assertTrue(result.unchecked().get(0).startsWith("m.Elsewhere into other.lib.Thing, client and server: "), result.unchecked().get(0));
		assertTrue(result.unchecked().get(1).startsWith("m.Optional into net.minecraft.Maybe"), result.unchecked().get(1));
		assertTrue(result.unchecked().get(2).startsWith("m.Referred" + ON_WORLD), result.unchecked().get(2));
	}

	@Test
	void listsAMixinOfNoClassItLooksAtAsUnchecked() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Jdk", "@Mixin(String.class) abstract class Jdk { }").check();
		assertEquals(List.of(), result.faults());
		assertEquals(List.of("m.Jdk: it names no class that is looked at"), result.unchecked());
	}

	/** As three seams of 1.20.1 had, which were loaded and did nothing. */
	@Test
	void namesMixinsThatNoConfigLists() throws Exception {
		OwnMixinCheck.Result result = game().unlisted("Forgotten", mixin("Forgotten { }")).check();
		assertFaults(result, List.of(List.of("io.github.cmdralph.fabricatedfml.test.mixin.Forgotten: no config lists this mixin")));
		assertEquals(List.of(), result.unchecked());
	}

	/** Each side has its own game. */
	@Test
	void namesTargetsThatASideLacks() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Gone", "@Mixin(targets = \"net.minecraft.Gone\") abstract class Gone { }")
				.mixin("Screened", "@Mixin(Screen.class) abstract class Screened { }").check();
		assertFaults(result, List.of(List.of("m.Gone into net.minecraft.Gone, client and server: ", "not there"),
				List.of("m.Screened into net.minecraft.Screen, server: ", "not there")));
	}

	/** What one mixin merges in is there for those Mixin applies after it, and not for those before. */
	@Test
	void seesWhatEarlierMixinsOfOursMergeIn() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Bringing", mixin("Bringing { public void ffml$brought() { } }"))
				.mixin("After", "@Mixin(value = World.class, priority = 1100) abstract class After { @Shadow public abstract void ffml$brought(); }")
				.mixin("Before", "@Mixin(value = World.class, priority = 900) abstract class Before { @Shadow public abstract void ffml$brought(); }")
				.check();
		assertFaults(result, List.of(List.of("m.Before" + ON_WORLD, "ffml$brought")));
	}

	/** The mod's own mixins are applied to the game as it is, too. */
	@Test
	void checksTheModsOwnMixinsWithoutAModOfThePlatforms() throws Exception {
		OwnMixinCheck.Result result = game().mixin("guard.mixins.json", "Guard", mixin("Guard { @Shadow public static int added; }")).check();
		assertFaults(result, List.of(List.of("m.Guard" + ON_WORLD, "added", " [only with no mod of the platform's installed]")));
	}

	@Test
	void namesListedClassesThatAreNoMixins() throws Exception {
		OwnMixinCheck.Result result = game().mixin("Plain", "abstract class Plain { }").check();
		assertFaults(result, List.of(List.of("m/Plain: test.mixins.json lists it", "@Mixin")));
	}
}
