package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.mixin.Additions;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** Finishes the mixins we write ourselves, where Java or the choice by Minecraft version leaves something open. */
final class OurMixins {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	/** What a mixin has that names no priority. */
	private static final int MODS_PRIORITY = 1000;
	private static final List<String> MIXINS = List.of("Lcom/llamalad7/mixinextras/", "Lorg/spongepowered/asm/mixin/");

	private OurMixins() {
	}

	/** Lists the mixins that are there in a config that leaves it open; those in the package {@code client} are for the client. */
	static void list(Map<String, byte[]> ours, String config) throws JsonException {
		Map<String, Object> json = Json.parseObject(new String(ours.get(config), StandardCharsets.UTF_8));
		String folder = String.valueOf(json.get("package")).replace('.', '/') + "/";
		List<String> common = new ArrayList<>();
		List<String> client = new ArrayList<>();
		ours.forEach((path, data) -> {
			if (!path.startsWith(folder) || !path.endsWith(".class") || !isMixin(read(data, ClassReader.SKIP_CODE))) return;
			String name = path.substring(folder.length(), path.length() - ".class".length()).replace('/', '.');
			(name.startsWith("client.") ? client : common).add(name);
		});
		json.put("mixins", common.stream().sorted().toList());
		json.put("client", client.stream().sorted().toList());
		ours.put(config, Json.write(json, true).getBytes(StandardCharsets.UTF_8));
	}

	/** Mixin takes a public static method into the target only when it is marked as the compiler's, which Java can't say. */
	static void openStatics(Map<String, byte[]> ours) {
		for (Map.Entry<String, byte[]> file : ours.entrySet()) {
			if (!file.getKey().endsWith(".class")) continue;
			ClassNode node = read(file.getValue(), 0);
			if (!isMixin(node) || (node.access & Opcodes.ACC_INTERFACE) != 0) continue;
			boolean changed = false;
			for (MethodNode method : node.methods) {
				int open = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
				if ((method.access & (open | Opcodes.ACC_SYNTHETIC)) != open || isMixins(method)) continue;
				method.access |= Opcodes.ACC_SYNTHETIC;
				changed = true;
			}
			if (!changed) continue;
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			file.setValue(writer.toByteArray());
		}
	}

	/**
	 * Mixin lets a mod's mixin change a method that another mixin added only when that one's priority is lower. On the
	 * platform the method is the class's own, so any mixin may.
	 */
	static void requireChangeable(Map<String, List<String>> byHand, Map<String, byte[]> ours) {
		List<String> closed = new ArrayList<>();
		ours.forEach((path, data) -> {
			if (!path.endsWith(".class")) return;
			ClassNode mixin = read(data, ClassReader.SKIP_CODE);
			if (!isMixin(mixin) || priority(mixin) < MODS_PRIORITY) return;
			Additions.of(mixin.name, data).forEach((target, members) -> members.stream()
					.filter(member -> member.contains("(") && byHand.getOrDefault(target, List.of()).contains(member))
					.forEach(member -> closed.add(mixin.name + " adds " + target + "#" + member)));
		});
		if (!closed.isEmpty()) throw new IllegalStateException("No mixin of a mod could change these, for the priority isn't under " + MODS_PRIORITY + ": " + closed);
	}

	private static int priority(ClassNode mixin) {
		for (AnnotationNode annotation : mixin.invisibleAnnotations) {
			if (!annotation.desc.equals(MIXIN)) continue;
			int at = annotation.values.indexOf("priority");
			if (at >= 0) return (Integer) annotation.values.get(at + 1);
		}
		return MODS_PRIORITY;
	}

	/** Whether Mixin does something else with the method. */
	private static boolean isMixins(MethodNode method) {
		return method.visibleAnnotations != null && method.visibleAnnotations.stream()
				.anyMatch(annotation -> MIXINS.stream().anyMatch(annotation.desc::startsWith));
	}

	static boolean isMixin(ClassNode node) {
		return node.invisibleAnnotations != null && node.invisibleAnnotations.stream().anyMatch(annotation -> annotation.desc.equals(MIXIN));
	}

	private static ClassNode read(byte[] data, int options) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, options);
		return node;
	}
}
