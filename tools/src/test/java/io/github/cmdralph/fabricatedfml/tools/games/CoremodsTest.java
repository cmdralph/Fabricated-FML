package io.github.cmdralph.fabricatedfml.tools.games;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;

/** Forge's coremods done ahead of time, on classes that have what they look for. */
class CoremodsTest {
	private static final String SPAWN = "(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/DifficultyInstance;"
			+ "Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/world/entity/SpawnGroupData;Lnet/minecraft/nbt/CompoundTag;)"
			+ "Lnet/minecraft/world/entity/SpawnGroupData;";
	private static final String SPAWNER = "net/minecraft/world/level/Spawner";
	private static final List<String> SCRIPTS = List.of("coremods/field_to_method.js", "coremods/method_redirector.js");

	/** A class with a private field, the method that gives it and one more method that reads it. */
	private static void getter(ClassWriter writer, String owner, String field, String method) {
		writer.visitField(Opcodes.ACC_PRIVATE, field, "Ljava/lang/String;", null, null).visitEnd();
		for (String name : new String[] {method, "length"}) {
			boolean reader = name.equals("length");
			Built.method(writer, Opcodes.ACC_PUBLIC, name, reader ? "()I" : "()Ljava/lang/String;", code -> {
				code.visitVarInsn(Opcodes.ALOAD, 0);
				code.visitFieldInsn(Opcodes.GETFIELD, owner, field, "Ljava/lang/String;");
				if (reader) code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "length", "()I", false);
				code.visitInsn(reader ? Opcodes.IRETURN : Opcodes.ARETURN);
			});
		}
	}

	private static Map<String, byte[]> game() {
		Map<String, byte[]> game = new HashMap<>();
		Coremods.GETTERS.stream().collect(Collectors.groupingBy(Coremods.Getter::owner)).forEach((owner, getters) -> game.put(owner + ".class",
				Built.type(owner, "java/lang/Object", writer -> getters.forEach(one -> {
					writer.visitField(Opcodes.ACC_PRIVATE, one.field(), "Ljava/lang/Object;", null, null).visitEnd();
					Built.method(writer, Opcodes.ACC_PUBLIC, one.method(), "()Ljava/lang/Object;", code -> {
						code.visitVarInsn(Opcodes.ALOAD, 0);
						code.visitFieldInsn(Opcodes.GETFIELD, owner, one.field(), "Ljava/lang/Object;");
						code.visitInsn(Opcodes.ARETURN);
					});
				}))));
		game.put(SPAWNER + ".class", Built.type(SPAWNER, "java/lang/Object", writer -> Built.method(writer, Opcodes.ACC_STATIC, "spawn",
				"(Lnet/minecraft/world/entity/Mob;)V", code -> {
					code.visitVarInsn(Opcodes.ALOAD, 0);
					for (int i = 0; i < 5; i++) code.visitInsn(Opcodes.ACONST_NULL);
					code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/Zombie", "m_6518_", SPAWN, false);
					code.visitInsn(Opcodes.POP);
					code.visitInsn(Opcodes.RETURN);
				})));
		return game;
	}

	private static Map<String, byte[]> forge() {
		Map<String, byte[]> forge = new HashMap<>(Built.files(
				"META-INF/coremods.json", "{\"one\": \"coremods/field_to_method.js\", \"two\": \"coremods/method_redirector.js\"}",
				"coremods/field_to_instanceof.json", "{}",
				"coremods/finalize_spawn_targets.json", "[\"" + SPAWNER + "\"]"));
		for (String script : SCRIPTS) forge.put(script, script.getBytes(StandardCharsets.UTF_8));
		return forge;
	}

	private static Map<String, String> known() {
		return SCRIPTS.stream().collect(Collectors.toMap(s -> s, s -> Hashing.sha256(s.getBytes(StandardCharsets.UTF_8))));
	}

	private static List<String> calls(Map<String, byte[]> game, String owner, String method) {
		ClassNode type = new ClassNode();
		new ClassReader(game.get(owner + ".class")).accept(type, 0);
		List<String> calls = new ArrayList<>();
		for (MethodNode each : type.methods) {
			if (!each.name.equals(method)) continue;
			for (AbstractInsnNode insn : each.instructions) {
				if (insn instanceof MethodInsnNode call) calls.add(call.getOpcode() + " " + call.owner + "." + call.name);
			}
		}
		return calls;
	}

	@Test
	void theCoremodsChangeTheClassesTheyName() throws IOException {
		Map<String, byte[]> game = game();
		Map<String, Integer> replaced = Coremods.apply(forge(), game, known());
		assertEquals(1, replaced.get(SPAWNER));
		assertEquals(List.of(Opcodes.INVOKESTATIC + " net/minecraftforge/event/ForgeEventFactory.onFinalizeSpawn"), calls(game, SPAWNER, "spawn"));
		// Only the getter reads the field here, and it goes on doing so.
		assertEquals(0, replaced.get("net/minecraft/world/item/BucketItem"));
		assertEquals(List.of(), calls(game, "net/minecraft/world/item/BucketItem", "getFluid"));
	}

	@Test
	void aReadOutsideTheGetterBecomesACallOfIt() throws GameException {
		byte[] data = Built.type("a/Holder", "java/lang/Object", writer -> getter(writer, "a/Holder", "f_1_", "get"));
		ClassNode type = new ClassNode();
		new ClassReader(data).accept(type, 0);
		assertEquals(1, Coremods.redirect(type, "f_1_", "get"));
		ClassWriter writer = new ClassWriter(0);
		type.accept(writer);
		Map<String, byte[]> game = Map.of("a/Holder.class", writer.toByteArray());
		assertEquals(List.of(Opcodes.INVOKEVIRTUAL + " a/Holder.get", Opcodes.INVOKEVIRTUAL + " java/lang/String.length"),
				calls(game, "a/Holder", "length"));
		assertEquals(List.of(), calls(game, "a/Holder", "get"));
		assertThrows(GameException.class, () -> Coremods.redirect(type, "f_2_", "get"));
		assertThrows(GameException.class, () -> Coremods.redirect(type, "f_1_", "other"));
		type.fields.get(0).access = Opcodes.ACC_PUBLIC;
		assertThrows(GameException.class, () -> Coremods.redirect(type, "f_1_", "get"));
	}

	private static void refused(String message, Map<String, byte[]> forge, Map<String, byte[]> game) {
		GameException refusal = assertThrows(GameException.class, () -> Coremods.apply(forge, game, known()));
		assertTrue(refusal.getMessage().contains(message), refusal.getMessage());
	}

	@Test
	void aCoremodThatNobodyPortedStopsTheBuild() {
		Map<String, byte[]> changed = forge();
		changed.put("coremods/method_redirector.js", new byte[] {1});
		refused("nobody has ported", changed, game());

		Map<String, byte[]> more = forge();
		more.put("META-INF/coremods.json", "{\"new\": \"coremods/new.js\"}".getBytes(StandardCharsets.UTF_8));
		refused("coremods/new.js", more, game());

		Map<String, byte[]> fewer = forge();
		fewer.put("META-INF/coremods.json", "{\"one\": \"coremods/field_to_method.js\"}".getBytes(StandardCharsets.UTF_8));
		refused("lacks a coremod", fewer, game());

		Map<String, byte[]> data = forge();
		data.put("coremods/field_to_instanceof.json", "{\"a\": {}}".getBytes(StandardCharsets.UTF_8));
		refused("lists changes", data, game());

		Map<String, byte[]> bouncer = game();
		bouncer.put("net/minecraft/network/play/client/CClientSettingsPacket.class", new byte[0]);
		refused("add_bouncer_method.js", forge(), bouncer);
	}

	@Test
	void unreadableDataAndMissingTargetsStopTheBuild() {
		for (String targets : List.of("{}", "[]", "[1]", "no json")) {
			Map<String, byte[]> forge = forge();
			forge.put("coremods/finalize_spawn_targets.json", targets.getBytes(StandardCharsets.UTF_8));
			refused("finalize_spawn_targets.json", forge, game());
		}
		Map<String, byte[]> without = forge();
		without.remove("META-INF/coremods.json");
		refused("no META-INF/coremods.json", without, game());
		Map<String, byte[]> game = game();
		game.remove(SPAWNER + ".class");
		refused("isn't in the game", forge(), game);
	}
}
