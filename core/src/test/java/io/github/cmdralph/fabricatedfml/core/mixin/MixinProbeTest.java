package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

class MixinProbeTest {
	private static final String WORLD = "game/World";
	private static final Map<String, byte[]> GAME = MixinFixture.classes("""
			package game;
			public class World {
				public void load() {
					int result = 1;
					for (int i = 0; i < 2; i++) use(i);
					use(result);
				}
				public void use(int what) { }
			}
			""");

	/** Mixin only looks a variable's name up where a frame, a load or a store says that the variable is there. */
	@Test
	void aNameThatIsThereAtThePointButNotWhereMixinAsksForItIsMissing() {
		assertEquals(List.of(), missing(GAME.get(WORLD)));
		ClassNode world = new ClassNode();
		new ClassReader(GAME.get(WORLD)).accept(world, ClassReader.EXPAND_FRAMES);
		MethodNode load = world.methods.stream().filter(method -> method.name.equals("load")).findFirst().orElseThrow();
		AbstractInsnNode end = load.instructions.getLast();
		while (end.getOpcode() != Opcodes.RETURN) end = end.getPrevious();
		LabelNode late = new LabelNode();
		load.instructions.insertBefore(end, late);
		LocalVariableNode result = load.localVariables.stream().filter(one -> one.name.equals("result")).findFirst().orElseThrow();
		result.start = late;
		ClassWriter writer = new ClassWriter(0);
		world.accept(writer);
		assertEquals(1, missing(writer.toByteArray()).size());
	}

	/** Whatever it is asked, a probe whose work has run out says what it can't tell, and ends nothing. */
	@Test
	void workThatRunsOutEndsNoQuestion() {
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("""
				@Mixin(World.class)
				abstract class Writing {
					public void more() { }
					private void own() { use(1); }
					@Shadow public void use(int what) { }
				}
				"""), "package game; public class World { public void use(int what) { } }")
				.forEach((type, data) -> files.put(type + ".class", data));
		files.put("mod.json", """
				{"required": true, "package": "mod", "mixins": ["Writing"], "plugin": "mod.Plugin", "overwrites": {"requireAnnotations": true}}
				""".getBytes(StandardCharsets.UTF_8));
		MixinProbe enough = new MixinProbe(GAME::get, List.of("mod.json"), files::get, true, MixinProbe.WORK);
		assertEquals(Set.of("more()V", "own()V"), enough.writes(WORLD).stream().filter(method -> !method.startsWith("use")).collect(Collectors.toSet()));
		assertEquals(Set.of("own()V"), enough.keeps(WORLD));

		MixinProbe none = new MixinProbe(GAME::get, List.of("mod.json"), files::get, true, 0);
		assertEquals(Set.of(), none.writes(WORLD));
		assertEquals(Map.of(), none.skippable(WORLD));
		assertEquals(Set.of(), none.keeps(WORLD));
	}

	/** Where the variable is missing that a handler at the end of the method takes by its name. */
	private static List<Integer> missing(byte[] world) {
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("""
				@Mixin(World.class)
				abstract class Taking {
					@Inject(method = "load", at = @At("RETURN"))
					private void at(CallbackInfo info, @com.llamalad7.mixinextras.sugar.Local(name = "result") int value) { }
				}
				"""), "package game; public class World { }").forEach((type, data) -> files.put(type + ".class", data));
		files.put("mod.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"Taking\"]}".getBytes(StandardCharsets.UTF_8));
		MixinProbe probe = new MixinProbe(GAME::get, List.of("mod.json"), files::get, true, MixinProbe.WORK);
		MixinProbe.Look look = probe.look(WORLD, new ClassIndex(name -> name.equals(WORLD) ? world : GAME.get(name)));
		MixinProbe.Point named = look.points().values().stream().filter(point -> point.kind() == MixinProbe.Kind.NAMED).findFirst().orElseThrow();
		return IntStream.range(0, named.positions().size()).filter(i -> named.seen().get(i).isEmpty()).mapToObj(named.positions()::get).toList();
	}
}
