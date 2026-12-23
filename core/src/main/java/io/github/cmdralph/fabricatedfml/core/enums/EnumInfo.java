package io.github.cmdralph.fabricatedfml.core.enums;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What adding constants to an enum needs to know of it. The platform says it with annotations, which a mod's enum has in
 * its class, and the game's enums only in the platform's patched classes.
 *
 * @param constants    the names of the fields of the enum's own type
 * @param constructors the descriptors of those that new constants may use
 * @param missing      those the platform adds to the game's enum that aren't there yet
 * @param indexed      which of a constructor's own parameters is the ordinal, or -1
 * @param named        which of them is prefixed with the mod's id, or -1
 * @param network      the platform's {@code NetworkedEnum.NetworkCheck}, or null
 * @param patch        what the class still needs before constants can be added to it
 */
public record EnumInfo(Set<String> constants, Set<String> constructors, Set<String> missing, int indexed, int named, String network, EnumPatch patch) {
	public EnumInfo {
		constants = Collections.unmodifiableSet(new TreeSet<>(constants));
		constructors = Collections.unmodifiableSet(new TreeSet<>(constructors));
		missing = Collections.unmodifiableSet(new TreeSet<>(missing));
	}

	/**
	 * As the class itself says.
	 *
	 * @param api the internal name of the platform's enum extension package, with its slash
	 */
	public static EnumInfo of(ClassNode node, String api) {
		Set<String> constants = new TreeSet<>();
		for (FieldNode field : node.fields) {
			if (field.desc.equals(Type.getObjectType(node.name).getDescriptor())) constants.add(field.name);
		}
		Set<String> constructors = new TreeSet<>();
		for (MethodNode method : node.methods) {
			if (method.name.equals("<init>") && annotation(method.invisibleAnnotations, api + "ReservedConstructor") == null) constructors.add(method.desc);
		}
		EnumPatch patch = (node.access & Opcodes.ACC_ABSTRACT) == 0 ? EnumPatch.NONE : EnumPatch.lacking("it is abstract");
		return new EnumInfo(constants, constructors, Set.of(), index(node, api + "IndexedEnum"), index(node, api + "NamedEnum"), network(node, api), patch);
	}

	private static AnnotationNode annotation(List<AnnotationNode> annotations, String type) {
		if (annotations == null) return null;
		return annotations.stream().filter(annotation -> annotation.desc.equals("L" + type + ";")).findFirst().orElse(null);
	}

	private static Object value(AnnotationNode annotation) {
		if (annotation == null || annotation.values == null) return null;
		int name = annotation.values.indexOf("value");
		return name < 0 ? null : annotation.values.get(name + 1);
	}

	private static int index(ClassNode node, String type) {
		AnnotationNode annotation = annotation(node.invisibleAnnotations, type);
		if (annotation == null) return -1;
		return value(annotation) instanceof Integer index ? index : 0;
	}

	private static String network(ClassNode node, String api) {
		// An enum constant in an annotation is its type's descriptor and its name.
		return value(annotation(node.visibleAnnotations, api + "NetworkedEnum")) instanceof String[] constant ? constant[1] : null;
	}

	Map<String, Object> write() {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("constants", List.copyOf(constants));
		json.put("constructors", List.copyOf(constructors));
		json.put("missing", List.copyOf(missing));
		json.put("indexed", indexed);
		json.put("named", named);
		json.put("network", network);
		json.put("patch", patch.equals(EnumPatch.NONE) ? null : patch.write());
		return json;
	}

	static EnumInfo read(Map<?, ?> json) throws JsonException {
		return new EnumInfo(names(json, "constants"), names(json, "constructors"), names(json, "missing"), number(json, "indexed"), number(json, "named"),
				json.get("network") instanceof String network ? network : null, json.get("patch") == null ? EnumPatch.NONE : EnumPatch.read(json.get("patch")));
	}

	private static Set<String> names(Map<?, ?> json, String key) throws JsonException {
		if (!(json.get(key) instanceof List<?> list)) throw new JsonException("An enum of the table has no " + key);
		Set<String> names = new TreeSet<>();
		list.forEach(name -> names.add(String.valueOf(name)));
		return names;
	}

	private static int number(Map<?, ?> json, String key) throws JsonException {
		if (!(json.get(key) instanceof BigDecimal number)) throw new JsonException("An enum of the table has no " + key);
		return number.intValue();
	}
}
