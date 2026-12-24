package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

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

	private static final Map<String, byte[]> TRAVEL = MixinFixture.classes("""
			package game;
			public class World {
				int food;
				public void travel(boolean far, java.util.List<String> names) {
					if (far) {
						String from = "here";
						if (names == null) use("none");
						use(from);
					}
					food = 1;
				}
				public void use(String what) { }
			}
			""");

	/** As the obfuscated game, without variable tables: a variable that the frames no longer hold is not there for Mixin. */
	@Test
	void aVariableThatTheFramesDroppedIsCertainlyMissingWithoutATable() {
		MixinProbe.Point dropped = taken("@At(value = \"FIELD\", target = \"Lgame/World;food:I\", shift = At.Shift.AFTER)", "String");
		assertEquals(List.of(List.of()), dropped.seen());
		assertTrue(dropped.missing());
		// The call that the variable is loaded for, past the one that nothing has said it is there.
		MixinProbe.Point there = taken("@At(value = \"INVOKE\", target = \"Lgame/World;use(Ljava/lang/String;)V\", ordinal = 1)", "String");
		assertEquals(1, there.seen().get(0).size());
		assertFalse(there.missing());
	}

	/** Where a variable is told as any object, what isn't found may be that one. */
	@Test
	void aVariableThatMayBeOfAnotherTypeLeavesItOpen() {
		ClassNode world = new ClassNode();
		new ClassReader(TRAVEL.get(WORLD)).accept(world, ClassReader.EXPAND_FRAMES);
		MethodNode travel = world.methods.stream().filter(method -> method.name.equals("travel")).findFirst().orElseThrow();
		// An element of a list is of the type that no instruction says: what the call returns, an object.
		InsnList stored = new InsnList();
		stored.add(new VarInsnNode(Opcodes.ALOAD, 2));
		stored.add(new InsnNode(Opcodes.ICONST_0));
		stored.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, "java/util/List", "get", "(I)Ljava/lang/Object;", true));
		stored.add(new VarInsnNode(Opcodes.ASTORE, travel.maxLocals));
		travel.maxLocals++;
		travel.instructions.insert(stored);
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
		world.accept(writer);
		MixinProbe.Point point = taken(writer.toByteArray(), "@At(value = \"FIELD\", target = \"Lgame/World;food:I\")", "Integer");
		assertTrue(point.guessed());
		assertFalse(point.missing());
	}

	private static MixinProbe.Point taken(String at, String type) {
		return taken(TRAVEL.get(WORLD), at, type);
	}

	/** What a handler at {@code at} takes of {@code travel}, in a class without variable tables. */
	private static MixinProbe.Point taken(byte[] world, String at, String type) {
		ClassWriter stripped = new ClassWriter(0);
		new ClassReader(world).accept(stripped, ClassReader.SKIP_DEBUG);
		byte[] bytes = stripped.toByteArray();
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("""
				@Mixin(World.class)
				abstract class Taking {
					@Inject(method = "travel", at = %s)
					private void at(CallbackInfo info, @com.llamalad7.mixinextras.sugar.Local %s value) { }
				}
				""".formatted(at, type)), "package game; public class World { }").forEach((name, data) -> files.put(name + ".class", data));
		files.put("mod.json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"Taking\"]}".getBytes(StandardCharsets.UTF_8));
		MixinProbe probe = new MixinProbe(TRAVEL::get, List.of("mod.json"), files::get, true, MixinProbe.WORK);
		MixinProbe.Look look = probe.look(WORLD, new ClassIndex(name -> name.equals(WORLD) ? bytes : TRAVEL.get(name)));
		return look.points().values().stream().filter(point -> point.kind() == MixinProbe.Kind.LOCAL).findFirst().orElseThrow();
	}
}
