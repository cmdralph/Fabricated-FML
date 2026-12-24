package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * Forge's own coremods, done to the game ahead of time: nothing on Fabric would run their JavaScript. Ported from the
 * scripts in Forge's jar and from {@code ASMAPI.redirectFieldToMethod} of CoreMods (see NOTICE). The scripts are data here:
 * each one is known by its hash, so a changed one stops the build until it has been read again. Names are SRG names, which
 * the game has before it is renamed.
 */
final class Coremods {
	private static final String LIST = "META-INF/coremods.json";
	/** By script, its SHA-256 in Forge 47.4.32. */
	private static final Map<String, String> KNOWN = Map.of(
			"coremods/field_to_method.js", "51d31f71a38cb5338b1f05912c26476ef52b30e3519f68f0d5b1113bfb1192dd",
			"coremods/method_redirector.js", "f677f02f72d83d2562e69e755723d30cb48599db7a950b446f2a4baf9074981e",
			// Does what its data file lists, which is nothing.
			"coremods/field_to_instanceof.js", "10f2581e03a060a635952fdccbb3cc60e8d30f613fb7211bf1fbc160098bd825",
			// Changes a class of a game of another age.
			"coremods/add_bouncer_method.js", "32a4830bc4274e6c3373d0b85d8b43b3e97cab4ae4a7fcf9d36b44f4b58c8ac5");
	private static final String INSTANCEOF_DATA = "coremods/field_to_instanceof.json";
	private static final String BOUNCER_TARGET = "net/minecraft/network/play/client/CClientSettingsPacket";
	private static final String SPAWN_TARGETS = "coremods/finalize_spawn_targets.json";

	/** A field whose readers call a method of the class instead. */
	record Getter(String owner, String field, String method) {
	}

	/** The table of {@code field_to_method.js}. */
	static final List<Getter> GETTERS = List.of(
			new Getter("net/minecraft/world/level/biome/Biome", "f_47437_", "getModifiedClimateSettings"),
			new Getter("net/minecraft/world/level/biome/Biome", "f_47443_", "getModifiedSpecialEffects"),
			new Getter("net/minecraft/world/level/levelgen/structure/Structure", "f_226555_", "getModifiedStructureSettings"),
			new Getter("net/minecraft/world/effect/MobEffectInstance", "f_19502_", "m_19544_"),
			new Getter("net/minecraft/world/level/block/LiquidBlock", "f_54689_", "getFluid"),
			new Getter("net/minecraft/world/item/BucketItem", "f_40687_", "getFluid"),
			new Getter("net/minecraft/world/level/block/StairBlock", "f_56858_", "getModelBlock"),
			new Getter("net/minecraft/world/level/block/StairBlock", "f_56859_", "getModelState"),
			new Getter("net/minecraft/world/level/block/FlowerPotBlock", "f_53525_", "m_53560_"),
			new Getter("net/minecraft/world/item/ItemStack", "f_41589_", "m_41720_"));

	/** The one replacement of {@code method_redirector.js}: a call of {@code Mob.finalizeSpawn} becomes one of Forge's. */
	private static final String SPAWN = "m_6518_";
	private static final String SPAWN_ARGUMENTS = "Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/DifficultyInstance;"
			+ "Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/world/entity/SpawnGroupData;Lnet/minecraft/nbt/CompoundTag;";
	private static final String SPAWN_RESULT = "Lnet/minecraft/world/entity/SpawnGroupData;";
	private static final String SPAWN_DESCRIPTOR = "(" + SPAWN_ARGUMENTS + ")" + SPAWN_RESULT;

	private Coremods() {
	}

	/**
	 * Changes the classes that the coremods of {@code forge} target.
	 *
	 * @param forge the files of Forge's universal jar
	 * @param game  the patched game with SRG names, by entry, which is changed
	 * @return for each class that a coremod names, by its SRG-side internal name, how many instructions were replaced
	 */
	static Map<String, Integer> apply(Map<String, byte[]> forge, Map<String, byte[]> game) throws IOException {
		return apply(forge, game, KNOWN);
	}

	/** @param known by script, the hash it has to have */
	static Map<String, Integer> apply(Map<String, byte[]> forge, Map<String, byte[]> game, Map<String, String> known) throws IOException {
		check(forge, game, known);
		Map<String, Integer> replaced = new TreeMap<>();
		for (Getter getter : GETTERS) {
			ClassNode type = read(game, getter.owner());
			replaced.merge(getter.owner(), redirect(type, getter.field(), getter.method()), Integer::sum);
			write(game, type);
		}
		for (String target : spawnTargets(forge)) {
			ClassNode type = read(game, target);
			int count = finalizeSpawns(type);
			replaced.merge(target, count, Integer::sum);
			if (count > 0) write(game, type);
		}
		return replaced;
	}

	private static void check(Map<String, byte[]> forge, Map<String, byte[]> game, Map<String, String> known) throws IOException {
		Map<String, Object> listed = object(forge, LIST);
		for (Object script : listed.values()) {
			String hash = script instanceof String path ? known.get(path) : null;
			byte[] data = hash == null ? null : forge.get(script);
			if (data == null || !hash.equals(Hashing.sha256(data))) {
				throw new GameException("Forge has a coremod that nobody has ported yet: " + script);
			}
		}
		if (listed.size() != known.size()) throw new GameException("Forge lacks a coremod that is ported here: " + listed.values());
		if (!object(forge, INSTANCEOF_DATA).isEmpty()) throw new GameException(INSTANCEOF_DATA + " lists changes that nobody has ported yet");
		if (game.containsKey(BOUNCER_TARGET + ".class")) throw new GameException("add_bouncer_method.js has a target here: " + BOUNCER_TARGET);
	}

	private static Map<String, Object> object(Map<String, byte[]> forge, String path) throws IOException {
		try {
			return Json.parseObject(text(forge, path));
		} catch (JsonException e) {
			throw new GameException(path + " of Forge can't be read: " + e.getMessage(), e);
		}
	}

	private static List<String> spawnTargets(Map<String, byte[]> forge) throws IOException {
		try {
			Object parsed = Json.parse(text(forge, SPAWN_TARGETS));
			if (parsed instanceof List<?> names && !names.isEmpty() && names.stream().allMatch(String.class::isInstance)) {
				return names.stream().map(String.class::cast).toList();
			}
			throw new GameException(SPAWN_TARGETS + " of Forge is no list of classes");
		} catch (JsonException e) {
			throw new GameException(SPAWN_TARGETS + " of Forge can't be read: " + e.getMessage(), e);
		}
	}

	private static String text(Map<String, byte[]> forge, String path) throws GameException {
		byte[] data = forge.get(path);
		if (data == null) throw new GameException("Forge's jar has no " + path);
		return new String(data, StandardCharsets.UTF_8);
	}

	private static ClassNode read(Map<String, byte[]> game, String name) throws GameException {
		byte[] data = game.get(name + ".class");
		if (data == null) throw new GameException("A coremod's target isn't in the game: " + name);
		ClassNode type = new ClassNode();
		new ClassReader(data).accept(type, 0);
		return type;
	}

	/** A replacement takes from and leaves on the stack what was there, so frames and sizes stay as they are. */
	private static void write(Map<String, byte[]> game, ClassNode type) {
		ClassWriter writer = new ClassWriter(0);
		type.accept(writer);
		game.put(type.name + ".class", writer.toByteArray());
	}

	/**
	 * {@code ASMAPI.redirectFieldToMethod}: every read of the private field outside the methods that give back its type
	 * becomes a call of the one that is named.
	 */
	static int redirect(ClassNode type, String fieldName, String methodName) throws GameException {
		List<FieldNode> fields = type.fields.stream().filter(field -> field.name.equals(fieldName)).toList();
		if (fields.size() != 1 || !Modifier.isPrivate(fields.get(0).access) || Modifier.isStatic(fields.get(0).access)) {
			throw new GameException(type.name + " has no single private field " + fieldName);
		}
		String signature = "()" + fields.get(0).desc;
		List<MethodNode> getters = type.methods.stream().filter(method -> method.name.equals(methodName) && method.desc.equals(signature))
				.toList();
		if (getters.size() != 1) throw new GameException(type.name + " has no single method " + methodName + signature);
		MethodNode getter = getters.get(0);
		int count = 0;
		for (MethodNode method : type.methods) {
			// Those of the field's own type, the getter among them, keep reading it.
			if (method.desc.equals(signature)) continue;
			for (AbstractInsnNode insn : method.instructions.toArray()) {
				if (insn.getOpcode() != Opcodes.GETFIELD || !((FieldInsnNode) insn).name.equals(fieldName)) continue;
				method.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, type.name, getter.name, getter.desc, false));
				count++;
			}
		}
		return count;
	}

	/** {@code method_redirector.js} on one of its targets. */
	static int finalizeSpawns(ClassNode type) {
		int count = 0;
		for (MethodNode method : type.methods) {
			for (AbstractInsnNode insn : method.instructions.toArray()) {
				if (insn.getOpcode() != Opcodes.INVOKEVIRTUAL) continue;
				MethodInsnNode call = (MethodInsnNode) insn;
				if (!call.name.equals(SPAWN) || !call.desc.equals(SPAWN_DESCRIPTOR)) continue;
				method.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraftforge/event/ForgeEventFactory",
						"onFinalizeSpawn", "(Lnet/minecraft/world/entity/Mob;" + SPAWN_ARGUMENTS + ")" + SPAWN_RESULT, false));
				count++;
			}
		}
		return count;
	}
}
