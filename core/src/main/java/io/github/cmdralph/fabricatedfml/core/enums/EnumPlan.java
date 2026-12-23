package io.github.cmdralph.fabricatedfml.core.enums;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The constants to add, as the launch leaves them for the runtime: a jar with the list, and for each enum an empty mixin,
 * which names it to Mixin so that the runtime gets its class to change.
 */
public final class EnumPlan {
	/** Where the list is in the jar. */
	public static final String PATH = "fabricated-fml/enum-plan.json";
	/** The package of the mixins, which the runtime's mixin config names. */
	public static final String PACKAGE = "io/github/cmdralph/fabricatedfml/enumtargets/";

	/**
	 * @param mixin   the simple name of the empty mixin into the enum
	 * @param entries in the order they are added in
	 */
	public record Target(String mixin, List<EnumEntry> entries) {
	}

	private EnumPlan() {
	}

	/** @param entries of all mods that are loaded */
	public static byte[] jar(Collection<EnumEntry> entries) throws IOException {
		Map<String, List<EnumEntry>> byTarget = new TreeMap<>();
		entries.forEach(entry -> byTarget.computeIfAbsent(entry.target(), target -> new ArrayList<>()).add(entry));
		Map<String, Object> json = new LinkedHashMap<>();
		Map<String, byte[]> files = new TreeMap<>();
		byTarget.forEach((target, list) -> {
			Collections.sort(list);
			String mixin = "Target" + json.size();
			List<Object> written = new ArrayList<>();
			for (EnumEntry entry : list) {
				Map<String, Object> one = EnumFile.write(entry);
				one.put("mod", entry.mod());
				written.add(one);
			}
			Map<String, Object> of = new LinkedHashMap<>();
			of.put("mixin", mixin);
			of.put("entries", written);
			json.put(target, of);
			files.put(PACKAGE + mixin + ".class", mixin(PACKAGE + mixin, target));
		});
		files.put(PATH, Json.write(json, false).getBytes(StandardCharsets.UTF_8));
		ByteArrayOutputStream jar = new ByteArrayOutputStream();
		DeterministicJarWriter.write(jar, files);
		return jar.toByteArray();
	}

	/** The targets by the enum's internal name, from the text at {@link #PATH}. */
	public static Map<String, Target> read(String text) throws JsonException {
		Map<String, Target> targets = new LinkedHashMap<>();
		for (Map.Entry<String, Object> one : Json.parseObject(text, Integer.MAX_VALUE).entrySet()) {
			if (!(one.getValue() instanceof Map<?, ?> target) || !(target.get("mixin") instanceof String mixin) || !(target.get("entries") instanceof List<?> list)) {
				throw new JsonException("The plan says nothing of " + one.getKey());
			}
			List<EnumEntry> entries = new ArrayList<>();
			for (Object written : list) {
				EnumEntry entry = written instanceof Map<?, ?> map && map.get("mod") instanceof String mod ? EnumFile.entry(map, mod, problem -> { }) : null;
				if (entry == null) throw new JsonException("The plan has an entry of " + one.getKey() + " that can't be read");
				entries.add(entry);
			}
			targets.put(one.getKey(), new Target(mixin, List.copyOf(entries)));
		}
		return targets;
	}

	private static byte[] mixin(String name, String target) {
		ClassNode mixin = new ClassNode();
		mixin.visit(Opcodes.V21, Opcodes.ACC_ABSTRACT | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
		AnnotationNode annotation = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
		annotation.values = new ArrayList<>(List.of("value", List.of(Type.getObjectType(target))));
		mixin.invisibleAnnotations = new ArrayList<>(List.of(annotation));
		ClassWriter writer = new ClassWriter(0);
		mixin.accept(writer);
		return writer.toByteArray();
	}
}
