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

	/** Before Mixin 0.16.5 a shifted {@code @At} takes all it matches. */
	@Test
	void aShiftedPointForgetsItsSpecifierInAnOldMod() {
		String point = """
				@Inject(method = "load", at = @At(value = "INVOKE%s", target = "Lgame/World;use(I)V", shift = At.Shift.AFTER))
				private void at(CallbackInfo info) { }
				""";
		Point all = noted(MixinLevel.LATEST, null, point.formatted(""));
		for (int level : new int[] {MixinLevel.OLDEST, MixinLevel.V0_10_0, 14000}) {
			assertEquals(all, noted(level, null, point.formatted(":LAST")), "level " + level);
		}
		for (int level : new int[] {MixinLevel.V0_16_5, MixinLevel.LATEST}) {
			assertEquals(1, noted(level, null, point.formatted(":LAST")).positions().size(), "level " + level);
		}
	}

	private static final String COUNTED = """
			@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lgame/World;use(I)V", ordinal = 1))
			private void at(CallbackInfo info) { }
			""";

	/**
	 * Below Mixin 0.17.1 the initialisers of the mixins' fields are in a constructor before anything is looked for in it. They
	 * aren't known without what every mod brings.
	 */
	@Test
	void whatIsCountedInAConstructorCantBeToldOfAModBelowSeventeenOne() {
		String sliced = """
				@Inject(method = "<init>", at = @At("RETURN"), slice = @Slice(from = @At(value = "INVOKE", target = "Lgame/World;use(I)V")))
				private void at(CallbackInfo info, @com.llamalad7.mixinextras.sugar.Local(ordinal = 0) int value) { }
				""";
		assertEquals(Kind.WHOLE, noted(MixinLevel.V0_17_0, null, COUNTED).kind());
		assertEquals(Kind.WHOLE, noted(MixinLevel.V0_17_0, null, sliced).kind());
		assertEquals(Kind.LOCAL, noted(MixinLevel.V0_17_0, null, sliced.replace("@At(value = \"INVOKE\", target = \"Lgame/World;use(I)V\")",
				"@At(\"HEAD\")")).kind(), "nothing is added in front of the head");
		assertEquals(Kind.PICKED, noted(MixinLevel.V0_17_0, null, COUNTED.replace(", ordinal = 1", "")).kind(),
				"what is added doesn't move the others");
		assertEquals(Kind.PICKED, noted(MixinLevel.V0_17_1, null, COUNTED).kind());
		assertEquals(Kind.PICKED, noted(MixinLevel.V0_17_0, null, COUNTED.replace("<init>", "load")).kind(), "no constructor");
	}

	private static Kind counted(int othersLevel, String othersFields) {
		MixinProbe probe = probe(MixinLevel.V0_17_0, COUNTED);
		Initialisers all = new Initialisers();
		probe.bring(all);
		probe(othersLevel, othersFields).bring(all);
		probe.among(all);
		return first(probe, null).kind();
	}

	@Test
	void onlyAnInitialiserThatCountsMakesItUncertain() {
		assertEquals(Kind.PICKED, counted(MixinLevel.V0_17_0, "int none;"));
		assertEquals(Kind.PICKED, counted(MixinLevel.V0_17_0, "private String kept = String.valueOf(3);"));
		String same = "{ ((World) (Object) this).use(3); }";
		assertEquals(Kind.WHOLE, counted(MixinLevel.V0_17_0, same));
		assertEquals(Kind.WHOLE, counted(MixinLevel.OLDEST, same));
		assertEquals(Kind.PICKED, counted(MixinLevel.V0_17_1, same), "merged after the points are found");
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
		return first(probe(level, handler), kind);
	}

	private static Point first(MixinProbe probe, Kind kind) {
		return probe.look(WORLD, new ClassIndex(GAME::get)).points().entrySet().stream().filter(entry -> entry.getKey().index() >= 0)
				.map(Map.Entry::getValue).filter(point -> kind == null || point.kind() == kind).findFirst().orElseThrow();
	}

	/** Of a mod with one mixin into the world. */
	private static MixinProbe probe(int level, String members) {
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("@Mixin(World.class)\nabstract class Taking {\n" + members + "}\n"),
				"package game; public class World { public void use(int what) { } }").forEach((type, data) -> files.put(type + ".class", data));
		files.put("mod.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"Taking\"]}".getBytes(StandardCharsets.UTF_8));
		return new MixinProbe(GAME::get, List.of("mod.json"), files::get, true, MixinProbe.WORK, level);
	}
}
