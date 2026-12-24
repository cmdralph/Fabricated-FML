package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Kind;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Point;

/** What is noted of the injectors of a mod that goes by Mixin's old rules, beside one that doesn't. */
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
				public void use(int what) { }
			}
			""");

	@Test
	void whatAnOldModTakesOfTheVariablesIsToldToo() {
		for (boolean old : new boolean[] {true, false}) {
			Point point = noted(old, Kind.LOCAL, """
					@Inject(method = "load", at = @At("RETURN"))
					private void at(CallbackInfo info, @com.llamalad7.mixinextras.sugar.Local(ordinal = 0) int value) { }
					""");
			assertEquals("first", point.seen().get(0).get(0).name(), "old rules: " + old);
		}
	}

	/** Before Mixin 0.16.5 a shifted {@code @At} takes all it matches, whatever its specifier says. */
	@Test
	void aShiftedPointThatForgetsItsSpecifierCantBeToldOfAnOldMod() {
		String handler = """
				@Inject(method = "load", at = @At(value = "INVOKE:LAST", target = "Lgame/World;use(I)V", shift = At.Shift.AFTER))
				private void at(CallbackInfo info) { }
				""";
		assertEquals(Kind.WHOLE, noted(true, null, handler).kind());
		assertEquals(Kind.PICKED, noted(false, null, handler).kind());
	}

	/** The old rules look for loads through the whole method, so a slice bounds nothing that an ordinal counts. */
	@Test
	void aSliceBoundsNoLoadOfAnOldMod() {
		String handler = """
				@ModifyVariable(method = "load", at = @At(value = "LOAD", ordinal = 0), ordinal = 0,
						slice = @Slice(from = @At("HEAD")))
				private int at(int value) { return value; }
				""";
		assertEquals(Kind.PICKED, noted(true, null, handler).kind());
		assertEquals(Kind.VARIABLES, noted(false, null, handler).kind());
	}

	/** The game without variable tables, so that no label comes between two stores. */
	private static byte[] stripped() {
		ClassWriter writer = new ClassWriter(0);
		new ClassReader(GAME.get(WORLD)).accept(writer, ClassReader.SKIP_DEBUG);
		return writer.toByteArray();
	}

	/** Mixin looks at a store at what follows it, and doesn't see a store that is right there. */
	@Test
	void aStoreThatFollowsAStoreIsNotPicked() {
		Point point = noted(stripped(), true, null, """
				@Inject(method = "load", at = @At("STORE"))
				private void at(CallbackInfo info) { }
				""");
		// The stores of first and second, and none of third, which takes what is left of the same value.
		assertEquals(2, point.positions().size());
	}

	/** The first point of that kind, or of any, that is noted of a handler in a mixin into the world. */
	private static Point noted(boolean old, Kind kind, String handler) {
		return noted(GAME.get(WORLD), old, kind, handler);
	}

	private static Point noted(byte[] world, boolean old, Kind kind, String handler) {
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("@Mixin(World.class)\nabstract class Taking {\n" + handler + "}\n"),
				"package game; public class World { }").forEach((type, data) -> files.put(type + ".class", data));
		files.put("mod.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"Taking\"]}".getBytes(StandardCharsets.UTF_8));
		MixinProbe probe = new MixinProbe(GAME::get, List.of("mod.json"), files::get, true, MixinProbe.WORK, old);
		MixinProbe.Look look = probe.look(WORLD, new ClassIndex(name -> name.equals(WORLD) ? world : GAME.get(name)));
		return look.points().entrySet().stream().filter(entry -> entry.getKey().index() >= 0)
				.map(Map.Entry::getValue).filter(point -> kind == null || point.kind() == kind).findFirst().orElseThrow();
	}
}
