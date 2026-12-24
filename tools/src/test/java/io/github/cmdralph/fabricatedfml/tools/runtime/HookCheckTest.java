package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

class HookCheckTest {
	private static final ClassShapes NO_SHAPES = new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of());
	private static final Map<String, byte[]> GAME = Compiled.compile(Map.of("g/World", """
			package g;
			public class World {
				public void tick() { step("a"); }
				public void step(String what) { }
			}
			"""), Map.of());
	private static final Map<String, byte[]> PLATFORM = Compiled.compile(Map.of("g/World", """
			package g;
			public class World {
				public void tick() { step("first"); step("a"); }
				public void step(String what) { }
			}
			"""), Map.of());
	private static final Map<String, byte[]> MIXIN = Compiled.compile(Map.of("org/spongepowered/asm/mixin/Mixin", """
			package org.spongepowered.asm.mixin;
			public @interface Mixin { Class<?>[] value() default {}; }
			""", "org/spongepowered/asm/mixin/Overwrite", """
			package org.spongepowered.asm.mixin;
			public @interface Overwrite { }
			"""), Map.of());

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	private static MethodNode tick(ClassNode node) {
		return node.methods.stream().filter(method -> method.name.equals("tick")).findFirst().orElseThrow();
	}

	/** The runtime library with a hook for {@code tick}. */
	private static Map<String, byte[]> library() throws Exception {
		ClassNode game = node(GAME.get("g/World.class"));
		MethodNode recipe = MethodRecipes.write("g/World", tick(game), tick(node(PLATFORM.get("g/World.class"))));
		return new TreeMap<>(Map.of(ClassRecipes.HOOKS + "g/World" + ClassRecipes.SUFFIX, ClassRecipes.write(game, List.of(recipe), List.of())));
	}

	/** A mixin that overwrites a method of the world, with its config. */
	private static Map<String, byte[]> mixin(String config, String method) {
		Map<String, byte[]> against = new TreeMap<>(GAME);
		against.putAll(MIXIN);
		Map<String, byte[]> files = new TreeMap<>(Compiled.compile(Map.of("m/WorldMixin", """
				package m;
				@org.spongepowered.asm.mixin.Mixin(g.World.class)
				abstract class WorldMixin {
					@org.spongepowered.asm.mixin.Overwrite public void %s { }
				}
				""".formatted(method)), against));
		files.put(config, "{\"package\": \"m\", \"client\": [\"WorldMixin\"]}".getBytes(StandardCharsets.UTF_8));
		return files;
	}

	private static Map<String, byte[]> mod(String method, String mixins) {
		Map<String, byte[]> files = mixin("api.mixins.json", method);
		files.put("fabric.mod.json", ("{\"id\": \"api\", \"mixins\": [" + mixins + "]}").getBytes(StandardCharsets.UTF_8));
		return files;
	}

	@Test
	void namesTheHookAFabricMixinNoLongerFits() throws Exception {
		List<String> found = HookCheck.find(library(), NO_SHAPES, GAME, List.of(mod("tick()", "\"api.mixins.json\"")));
		assertEquals(List.of("g/World#tick()V: api, m/WorldMixin: it replaces tick()V"), found);
		assertEquals(found, HookCheck.find(library(), NO_SHAPES, GAME,
				List.of(mod("tick()", "{\"config\": \"api.mixins.json\", \"environment\": \"client\"}"))));
	}

	/** Both are named: the one that no longer fits, and the one that can't be there without it. */
	@Test
	void namesWhatReliesOnAHookThatNoLongerFits() throws Exception {
		Map<String, byte[]> library = library();
		library.put(GamePatches.NEEDS, "{\"g/Other#pop()V\": [[\"g/World#tick()V\"]]}".getBytes(StandardCharsets.UTF_8));
		List<String> found = HookCheck.find(library, NO_SHAPES, GAME, List.of(mod("tick()", "\"api.mixins.json\"")));
		assertEquals(List.of("g/Other#pop()V: api, m/WorldMixin: it relies on g.World#tick, which stays the game's",
				"g/World#tick()V: api, m/WorldMixin: it replaces tick()V"), found);
		assertEquals(List.of(), HookCheck.find(library, NO_SHAPES, GAME, List.of()));
	}

	@Test
	void saysNothingOfMixinsThatStillFit() throws Exception {
		assertEquals(List.of(), HookCheck.find(library(), NO_SHAPES, GAME, List.of(mod("step(String what)", "\"api.mixins.json\""))));
		assertEquals(List.of(), HookCheck.find(library(), NO_SHAPES, GAME, List.of(mod("tick()", ""))));
	}

	@Test
	void namesTheRuleToWrite() {
		assertEquals("Mixins that fit the game don't fit these hooks. Settle each with a mixin of ours, or keep it the game's with its line "
				+ "in forge/hooks.rules:\n  game g/World#tick()V\n    for api, m/WorldMixin: it replaces tick()V",
				HookCheck.failure(List.of("g/World#tick()V: api, m/WorldMixin: it replaces tick()V"), "forge/hooks.rules"));
	}

	/** The mixin still fits the method; the hook takes its last call. */
	@Test
	void namesTheHookThatTookTheLastCallOfAMethodAMixinChanges() throws Exception {
		Map<String, byte[]> library = library();
		library.put(GamePatches.UNCALLED, "{\"client\": {\"g/World#step(Ljava/lang/String;)V\": [\"g/World#tick()V\"]}, \"server\": {}}"
				.getBytes(StandardCharsets.UTF_8));
		assertEquals(List.of("g/World#tick()V: api, m/WorldMixin: nothing would call g.World#step any more, which the mixin changes"),
				HookCheck.find(library, NO_SHAPES, GAME, List.of(mod("step(String what)", "\"api.mixins.json\""))));
	}

	@Test
	void looksAtOurOwnMixinsToo() throws Exception {
		Map<String, byte[]> library = library();
		library.putAll(mixin("fabricated-fml.some.mixins.json", "tick()"));
		List<String> found = HookCheck.find(library, NO_SHAPES, GAME, List.of());
		assertEquals(1, found.size());
		assertTrue(found.get(0).startsWith("g/World#tick()V: fabricated-fml, m/WorldMixin"), found.get(0));
	}

	/**
	 * The build judges a mod by the rules a launch would: those of the lowest Loader it accepts. By the older ones a shifted
	 * point takes all it matches.
	 */
	@Test
	void judgesEachModByTheRulesItsLoaderGoesBy() throws Exception {
		Map<String, byte[]> against = new TreeMap<>(GAME);
		against.putAll(MIXIN);
		against.putAll(Compiled.compile(Map.of("org/spongepowered/asm/mixin/injection/At", """
				package org.spongepowered.asm.mixin.injection;
				public @interface At {
					String value();
					String target() default "";
					Shift shift() default Shift.NONE;
					enum Shift { NONE, AFTER }
				}
				""", "org/spongepowered/asm/mixin/injection/Inject", """
				package org.spongepowered.asm.mixin.injection;
				public @interface Inject { String method(); At at(); int allow() default -1; }
				"""), Map.of()));
		Map<String, byte[]> files = new TreeMap<>(Compiled.compile(Map.of("m/WorldMixin", """
				package m;
				import org.spongepowered.asm.mixin.injection.At;
				import org.spongepowered.asm.mixin.injection.Inject;
				@org.spongepowered.asm.mixin.Mixin(g.World.class)
				abstract class WorldMixin {
					@Inject(method = "tick", at = @At(value = "INVOKE:LAST", target = "Lg/World;step(Ljava/lang/String;)V",
							shift = At.Shift.AFTER), allow = 1)
					private void after() { }
				}
				"""), against));
		files.put("api.mixins.json", "{\"package\": \"m\", \"mixins\": [\"WorldMixin\"]}".getBytes(StandardCharsets.UTF_8));
		String metadata = "{\"id\": \"api\", \"mixins\": [\"api.mixins.json\"], \"depends\": {\"fabricloader\": \"%s\"}}";
		files.put("fabric.mod.json", metadata.formatted(">=0.17.3").getBytes(StandardCharsets.UTF_8));
		assertEquals(List.of(), HookCheck.find(library(), NO_SHAPES, GAME, List.of(files)));
		files.put("fabric.mod.json", metadata.formatted(">=0.15").getBytes(StandardCharsets.UTF_8));
		List<String> found = HookCheck.find(library(), NO_SHAPES, GAME, List.of(files));
		assertEquals(1, found.size(), found.toString());
		assertTrue(found.get(0).startsWith("g/World#tick()V: api, m/WorldMixin"), found.get(0));
	}
}
