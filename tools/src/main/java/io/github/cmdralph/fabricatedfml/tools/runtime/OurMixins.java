package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** Finishes the mixins we write ourselves, where Java or the choice by Minecraft version leaves something open. */
final class OurMixins {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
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
