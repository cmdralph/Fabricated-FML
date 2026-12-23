package io.github.cmdralph.fabricatedfml.tools;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What the platform changes in the game only when it launches, on top of its patches: some private fields are read through
 * their getters, which its own code fills, and mobs are finished by its event. The class processors that do it come in a jar
 * inside the platform's; what they change is read out of them, so a new one can't go unnoticed.
 *
 * @param classes the patched game with these changes
 * @param getters the getters of the platform's making that are now asked in place of a field, as {@code class.name(args)ret}
 * @param asked   the methods that now ask a getter that only returns the field, as {@code class#name(args)ret}, with those
 *                getters as {@code name(args)ret}: that matters where a mod's subclass has its own
 */
public record LaunchChanges(Map<String, byte[]> classes, Set<String> getters, Map<String, Set<String>> asked) {
	private static final String PROVIDERS = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider";
	private static final String PACKAGE = "net/neoforged/neoforge/coremods/";
	private static final String GETTERS = PACKAGE + "ReplaceFieldWithGetterAccess";
	private static final String CALLS = PACKAGE + "MethodRedirector";
	private static final String MOB = "net/minecraft/world/entity/Mob";
	private static final String FINISH = "(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/DifficultyInstance;"
			+ "Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/SpawnGroupData;)Lnet/minecraft/world/entity/SpawnGroupData;";
	private static final String FINISHED = "finalize_spawn_targets.json";

	/**
	 * @param patched  the patched game's files
	 * @param platform the platform jar's files
	 * @throws IOException if the platform changes something in a way that isn't known here
	 */
	public static LaunchChanges of(Map<String, byte[]> patched, Map<String, byte[]> platform) throws IOException {
		LaunchChanges changes = new LaunchChanges(new TreeMap<>(patched), new TreeSet<>(), new TreeMap<>());
		for (Map.Entry<String, byte[]> nested : platform.entrySet()) {
			if (!nested.getKey().startsWith("META-INF/jarjar/") || !nested.getKey().endsWith(".jar")) continue;
			Map<String, byte[]> files = unpack(nested.getValue());
			if (!files.containsKey(PROVIDERS)) continue;
			for (String provider : new String(files.get(PROVIDERS), StandardCharsets.UTF_8).split("\\R")) {
				String name = provider.replaceFirst("#.*", "").strip().replace('.', '/');
				if (!name.isEmpty()) changes.apply(name, files);
			}
		}
		return changes;
	}

	private static Map<String, byte[]> unpack(byte[] jar) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) files.put(entry.getName(), zip.readAllBytes());
		}
		return files;
	}

	/** Does what the processors do that a provider makes, each from the text it is made with. */
	private void apply(String provider, Map<String, byte[]> files) throws IOException {
		String making = null;
		List<String> texts = new ArrayList<>();
		for (AbstractInsnNode insn : code(files, provider, "createProcessors")) {
			if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW) {
				if (making != null) throw unknown(provider, "making " + type.desc + " for " + making);
				making = type.desc;
				texts.clear();
			} else if (insn instanceof LdcInsnNode constant) {
				texts.add(String.valueOf(constant.cst));
			} else if (insn instanceof MethodInsnNode call && call.name.equals("<init>")) {
				if (GETTERS.equals(making) && texts.size() % 2 == 1) readThroughGetters(texts);
				else if (CALLS.equals(making) && texts.isEmpty()) finishThroughEvent(files);
				else throw unknown(provider, making + " with " + texts);
				making = null;
			}
		}
	}

	private static List<AbstractInsnNode> code(Map<String, byte[]> files, String type, String method) throws IOException {
		byte[] bytes = files.get(type + ".class");
		if (bytes == null) throw unknown(type, "it isn't in its jar");
		return NestedClasses.node(bytes, 0).methods.stream().filter(one -> one.name.equals(method)).findFirst()
				.map(one -> List.of(one.instructions.toArray())).orElseThrow(() -> unknown(type, "it has no " + method));
	}

	private static IOException unknown(String type, String what) {
		return new IOException("The platform changes the game at launch in a way that isn't known: " + type + ": " + what);
	}

	/** @param texts the class, then each field and its getter */
	private void readThroughGetters(List<String> texts) throws IOException {
		String name = texts.get(0).replace('.', '/');
		byte[] bytes = classes.get(name + ".class");
		if (bytes == null) throw unknown(name, "the game doesn't have it");
		ClassNode node = NestedClasses.node(bytes, 0);
		boolean changed = false;
		for (int i = 1; i < texts.size(); i += 2) {
			String field = texts.get(i);
			String desc = "()" + node.fields.stream().filter(one -> one.name.equals(field)).findFirst().map((FieldNode one) -> one.desc)
					.orElseThrow(() -> unknown(name, "it has no field " + field));
			String getter = texts.get(i + 1);
			MethodNode asked = node.methods.stream().filter(one -> one.name.equals(getter) && one.desc.equals(desc)).findFirst()
					.orElseThrow(() -> unknown(name, "it has no method " + getter + desc));
			boolean plain = List.of(asked.instructions.toArray()).stream().filter(insn -> insn.getOpcode() >= 0).count() == 3 && reads(asked, name, field);
			for (MethodNode method : node.methods) {
				if (method == asked) continue;
				for (ListIterator<AbstractInsnNode> code = method.instructions.iterator(); code.hasNext();) {
					if (!isRead(code.next(), name, field)) continue;
					code.set(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, name, getter, desc, false));
					if (plain) this.asked.computeIfAbsent(name + "#" + method.name + method.desc, key -> new TreeSet<>()).add(getter + desc);
					changed = true;
				}
			}
			if (!plain) getters.add(name + "." + getter + desc);
		}
		if (changed) classes.put(name + ".class", bytes(node));
	}

	private static boolean reads(MethodNode method, String type, String field) {
		for (AbstractInsnNode insn : method.instructions) {
			if (isRead(insn, type, field)) return true;
		}
		return false;
	}

	private static boolean isRead(AbstractInsnNode insn, String type, String field) {
		return insn instanceof FieldInsnNode read && read.getOpcode() == Opcodes.GETFIELD && read.owner.equals(type) && read.name.equals(field);
	}

	private void finishThroughEvent(Map<String, byte[]> files) throws IOException {
		Set<String> texts = new HashSet<>();
		for (AbstractInsnNode insn : code(files, CALLS, "<clinit>")) {
			if (insn instanceof LdcInsnNode constant) texts.add(String.valueOf(constant.cst));
		}
		if (!texts.equals(Set.of("finalizeSpawn", FINISH, FINISHED))) throw unknown(CALLS, "it is made with " + texts);
		for (String type : targets(files)) {
			byte[] bytes = classes.get(type + ".class");
			if (bytes == null) continue;
			ClassNode node = NestedClasses.node(bytes, 0);
			boolean changed = false;
			for (MethodNode method : node.methods) {
				for (ListIterator<AbstractInsnNode> code = method.instructions.iterator(); code.hasNext();) {
					if (!(code.next() instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKEVIRTUAL
							|| !call.name.equals("finalizeSpawn") || !call.desc.equals(FINISH)) continue;
					code.set(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/neoforged/neoforge/event/EventHooks", "finalizeMobSpawn",
							"(L" + MOB + ";" + FINISH.substring(1), false));
					changed = true;
				}
			}
			if (changed) classes.put(type + ".class", bytes(node));
		}
	}

	private static List<String> targets(Map<String, byte[]> files) throws IOException {
		byte[] listed = files.get(PACKAGE + FINISHED);
		if (listed == null) throw unknown(CALLS, "it has no " + FINISHED);
		try {
			return Json.asList(Json.parse(new String(listed, StandardCharsets.UTF_8))).stream().map(name -> String.valueOf(name).replace('.', '/')).toList();
		} catch (JsonException e) {
			throw unknown(CALLS, FINISHED + " can't be read: " + e.getMessage());
		}
	}

	private static byte[] bytes(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}
}
