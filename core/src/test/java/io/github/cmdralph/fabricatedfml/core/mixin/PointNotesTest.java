package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Kind;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Point;

/** What is noted of the injectors of a mod at the {@link MixinLevel} Loader gives it. */
class PointNotesTest {
	private static final String WORLD = "game/World";
	private static final Map<String, byte[]> GAME = MixinFixture.classes("""
			package game;
			public class World {
				public void load() {
					int first = 1;
					use(first);
					int second;
					int third = second = 2;
					use(second);
					use(third);
				}
				public World() {
					use(1);
					use(2);
				}
				public void again() {
					int first = 1;
					int second = 1;
					first = second = 2;
					use(first);
					use(second);
				}
				public void use(int what) { }
			}
			""");

	@Test
	void whatAnOldModTakesOfTheVariablesIsToldToo() {
		for (int level : new int[] {MixinLevel.OLDEST, MixinLevel.LATEST}) {
			Point point = noted(level, Kind.LOCAL, """
					@Inject(method = "load", at = @At("RETURN"))
					private void at(CallbackInfo info, @com.llamalad7.mixinextras.sugar.Local(ordinal = 0) int value) { }
					""");
			assertEquals("first", point.seen().get(0).get(0).name(), "level " + level);
		}
	}

	/** Before Mixin 0.16.5 a shifted {@code @At} takes all it matches, or as the end of a slice the first. */
	@Test
	void aShiftedPointThatForgetsItsSpecifierCantBeToldOfAnOldMod() {
		String point = """
				@Inject(method = "load", at = @At(value = "INVOKE:LAST", target = "Lgame/World;use(I)V", shift = At.Shift.AFTER))
				private void at(CallbackInfo info) { }
				""";
		String slice = """
				@Inject(method = "load", at = @At("RETURN"), slice = @Slice(from = @At(value = "INVOKE:LAST",
						target = "Lgame/World;use(I)V", shift = At.Shift.AFTER)))
				private void at(CallbackInfo info, @com.llamalad7.mixinextras.sugar.Local(ordinal = 0) int value) { }
				""";
		for (int level : new int[] {MixinLevel.OLDEST, MixinLevel.V0_10_0, 14000}) {
			assertEquals(Kind.WHOLE, noted(level, null, point).kind(), "level " + level);
			assertEquals(Kind.WHOLE, noted(level, null, slice).kind(), "slice at level " + level);
		}
		for (int level : new int[] {MixinLevel.V0_16_5, MixinLevel.LATEST}) {
			assertEquals(Kind.PICKED, noted(level, null, point).kind(), "level " + level);
			assertEquals(Kind.LOCAL, noted(level, null, slice).kind(), "slice at level " + level);
		}
	}

	/** Below Mixin 0.17.1 the initialisers of the mixins' fields are in a constructor before anything is looked for in it. */
	@Test
	void whatIsCountedInAConstructorCantBeToldOfAModBelowSeventeenOne() {
		String counted = """
				@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lgame/World;use(I)V", ordinal = 1))
				private void at(CallbackInfo info) { }
				""";
		String sliced = """
				@Inject(method = "<init>", at = @At("RETURN"), slice = @Slice(from = @At("HEAD")))
				private void at(CallbackInfo info, @com.llamalad7.mixinextras.sugar.Local(ordinal = 0) int value) { }
				""";
		String all = """
				@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lgame/World;use(I)V"))
				private void at(CallbackInfo info) { }
				""";
		assertEquals(Kind.WHOLE, noted(MixinLevel.V0_17_0, null, counted).kind());
		assertEquals(Kind.WHOLE, noted(MixinLevel.V0_17_0, null, sliced).kind());
		assertEquals(Kind.PICKED, noted(MixinLevel.V0_17_0, null, all).kind(), "what is added doesn't move the others");
		assertEquals(Kind.PICKED, noted(MixinLevel.V0_17_1, null, counted).kind());
		assertEquals(Kind.PICKED, noted(MixinLevel.V0_17_0, null, counted.replace("<init>", "load")).kind(), "no constructor");
	}

	/** The old rules look for loads through the whole method, so a slice bounds nothing that an ordinal counts. */
	@Test
	void aSliceBoundsNoLoadOfAnOldMod() {
		String handler = """
				@ModifyVariable(method = "load", at = @At(value = "LOAD", ordinal = 0), ordinal = 0,
						slice = @Slice(from = @At("HEAD")))
				private int at(int value) { return value; }
				""";
		assertEquals(Kind.PICKED, noted(MixinLevel.OLDEST, null, handler).kind());
		assertEquals(Kind.VARIABLES, noted(MixinLevel.V0_10_0, null, handler).kind());
	}

	/** Mixin looks at a store at what follows it, and doesn't see a store that is right there. */
	@Test
	void aStoreThatFollowsAStoreIsNotPicked() {
		String handler = """
				@ModifyVariable(method = "again", at = @At("STORE"), index = %d)
				private int at(int value) { return value; }
				""";
		assertEquals(2, noted(MixinLevel.LATEST, null, handler.formatted(2)).positions().size());
		assertEquals(1, noted(MixinLevel.LATEST, null, handler.formatted(1)).positions().size(), "the second store of first follows one");
	}

	/** The first point of that kind, or of any, that is noted of a handler in a mixin into the world. */
	private static Point noted(int level, Kind kind, String handler) {
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("@Mixin(World.class)\nabstract class Taking {\n" + handler + "}\n"),
				"package game; public class World { }").forEach((type, data) -> files.put(type + ".class", data));
		files.put("mod.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"Taking\"]}".getBytes(StandardCharsets.UTF_8));
		MixinProbe probe = new MixinProbe(GAME::get, List.of("mod.json"), files::get, true, MixinProbe.WORK, level);
		MixinProbe.Look look = probe.look(WORLD, new ClassIndex(GAME::get));
		return look.points().entrySet().stream().filter(entry -> entry.getKey().index() >= 0)
				.map(Map.Entry::getValue).filter(point -> kind == null || point.kind() == kind).findFirst().orElseThrow();
	}
}
