package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The runtime library's hand-written classes in the form the rest of the tool reads: in a package of the platform's, as
 * what holds for its code holds for ours, and with what a mixin shadows or reaches by an accessor named as the game has it.
 */
final class OwnMixins {
	private static final String OURS = "io/github/cmdralph/fabricatedfml/";
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
	private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
	private static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
	private static final String CONFIG = ".mixins.json";

	/**
	 * @param classes the classes by path
	 * @param mixins  by the name of a mixin config, the methods its mixins put into the game
	 */
	record Own(Map<String, byte[]> classes, Map<String, Set<Listing.Method>> mixins) {
	}

	private final Map<String, ClassNode> nodes = new TreeMap<>();
	/** The class of the game by a mixin into it; of several, the first. */
	private final Map<String, String> targets = new HashMap<>();
	/** What a mixin only names, as {@code mixin.name} with the descriptor, and what an accessor stands for. */
	private final Set<String> shadows = new HashSet<>();
	private final Map<String, Ref> accessors = new HashMap<>();

	/** The package of the platform's that ours go into. */
	private final String as;

	private OwnMixins(String platform) {
		this.as = platform + "ours/";
	}

	/**
	 * @param folders  of compiled classes and of resources
	 * @param platform what the names of the platform's classes start with
	 */
	static Own read(List<Path> folders, String platform) throws IOException {
		OwnMixins own = new OwnMixins(platform);
		Map<String, byte[]> configs = new TreeMap<>();
		for (Path folder : folders) {
			if (!Files.isDirectory(folder)) continue;
			try (Stream<Path> files = Files.walk(folder)) {
				for (Path file : files.filter(Files::isRegularFile).toList()) {
					if (file.toString().endsWith(".class")) own.add(Files.readAllBytes(file));
					else if (file.toString().endsWith(CONFIG)) configs.put(file.getFileName().toString(), Files.readAllBytes(file));
				}
			}
		}
		own.nodes.values().forEach(own::mixin);
		own.nodes.values().forEach(node -> node.methods.forEach(own::name));
		Map<String, byte[]> classes = new TreeMap<>();
		own.nodes.values().forEach(node -> classes.put(own.renamed(node.name) + ".class", own.moved(node)));
		Map<String, Set<Listing.Method>> mixins = new TreeMap<>();
		for (Map.Entry<String, byte[]> config : configs.entrySet()) mixins.put(config.getKey(), own.methods(config.getKey(), config.getValue()));
		return new Own(classes, mixins);
	}

	private void add(byte[] bytes) {
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
		nodes.put(node.name, node);
	}

	private void mixin(ClassNode node) {
		List<Object> targeted = new ArrayList<>();
		for (AnnotationNode mixin : annotations(node.visibleAnnotations, node.invisibleAnnotations)) {
			if (!mixin.desc.equals(MIXIN)) continue;
			for (String key : List.of("value", "targets")) {
				if (value(mixin, key) instanceof List<?> list) targeted.addAll(list);
			}
		}
		if (targeted.isEmpty()) return;
		String target = targeted.getFirst() instanceof Type type ? type.getInternalName() : targeted.getFirst().toString().replace('.', '/');
		targets.put(node.name, target);
		for (FieldNode field : node.fields) {
			if (has(annotations(field.visibleAnnotations, field.invisibleAnnotations), SHADOW)) shadows.add(node.name + "." + field.name + ":" + field.desc);
		}
		for (MethodNode method : node.methods) {
			String at = node.name + "." + method.name + method.desc;
			for (AnnotationNode one : annotations(method.visibleAnnotations, method.invisibleAnnotations)) {
				if (one.desc.equals(SHADOW)) shadows.add(at);
				if (one.desc.equals(ACCESSOR) || one.desc.equals(INVOKER)) accessors.put(at, reached(target, method, one));
			}
		}
	}

	/** What an accessor or an invoker stands for. All of ours say its name. */
	private static Ref reached(String target, MethodNode method, AnnotationNode accessor) {
		if (!(value(accessor, "value") instanceof String name)) throw new IllegalStateException(method.name + " doesn't say what of " + target + " it is for");
		boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
		if (accessor.desc.equals(INVOKER)) return new Ref(isStatic ? Opcodes.INVOKESTATIC : Opcodes.INVOKEVIRTUAL, target, name, method.desc);
		Type[] taken = Type.getArgumentTypes(method.desc);
		if (taken.length == 0) return new Ref(isStatic ? Opcodes.GETSTATIC : Opcodes.GETFIELD, target, name, Type.getReturnType(method.desc).getDescriptor());
		return new Ref(isStatic ? Opcodes.PUTSTATIC : Opcodes.PUTFIELD, target, name, taken[0].getDescriptor());
	}

	/** Names what a method uses as the game does. */
	private void name(MethodNode method) {
		for (AbstractInsnNode insn : method.instructions.toArray()) {
			if (insn instanceof FieldInsnNode field) {
				if (shadows.contains(field.owner + "." + field.name + ":" + field.desc)) field.owner = targets.get(field.owner);
			} else if (insn instanceof MethodInsnNode call) {
				String at = call.owner + "." + call.name + call.desc;
				Ref reached = accessors.get(at);
				if (reached != null) method.instructions.set(insn, use(reached));
				else if (shadows.contains(at)) call.owner = targets.get(call.owner);
			} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				for (int i = 0; i < dynamic.bsmArgs.length; i++) {
					if (!(dynamic.bsmArgs[i] instanceof Handle handle) || !shadows.contains(handle.getOwner() + "." + handle.getName() + handle.getDesc())) continue;
					dynamic.bsmArgs[i] = new Handle(handle.getTag(), targets.get(handle.getOwner()), handle.getName(), handle.getDesc(), handle.isInterface());
				}
			}
		}
	}

	private static AbstractInsnNode use(Ref ref) {
		return ref.isMethod() ? new MethodInsnNode(ref.opcode(), ref.owner(), ref.name(), ref.desc(), false)
				: new FieldInsnNode(ref.opcode(), ref.owner(), ref.name(), ref.desc());
	}

	private byte[] moved(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(new ClassRemapper(writer, new Remapper(Opcodes.ASM9) {
			@Override
			public String map(String name) {
				return renamed(name);
			}
		}));
		return writer.toByteArray();
	}

	private String renamed(String name) {
		return name.startsWith(OURS) ? as + name.substring(OURS.length()) : name;
	}

	private Set<Listing.Method> methods(String name, byte[] config) throws IOException {
		Map<String, Object> file;
		try {
			file = Json.parseObject(new String(config, StandardCharsets.UTF_8));
		} catch (JsonException e) {
			throw new IOException(name + " is broken: " + e.getMessage(), e);
		}
		String folder = String.valueOf(file.get("package")).replace('.', '/') + "/";
		Set<Listing.Method> methods = new TreeSet<>();
		for (String side : List.of("mixins", "client", "server")) {
			if (!(file.get(side) instanceof List<?> list)) continue;
			for (Object one : list) {
				ClassNode node = nodes.get(folder + String.valueOf(one).replace('.', '/'));
				if (node == null) throw new IOException(name + " lists " + one + ", which isn't there");
				for (MethodNode method : node.methods) {
					int none = Opcodes.ACC_ABSTRACT | Opcodes.ACC_SYNTHETIC;
					if ((method.access & none) != 0 || method.name.startsWith("<") || shadows.contains(node.name + "." + method.name + method.desc)) continue;
					methods.add(new Listing.Method(renamed(node.name), method.name + moved(method.desc), Listing.Kind.OVERRIDES, false));
				}
			}
		}
		return methods;
	}

	private String moved(String desc) {
		return desc.replace("L" + OURS, "L" + as);
	}

	private static boolean has(List<AnnotationNode> annotations, String desc) {
		return annotations.stream().anyMatch(one -> one.desc.equals(desc));
	}

	private static List<AnnotationNode> annotations(List<AnnotationNode> visible, List<AnnotationNode> invisible) {
		List<AnnotationNode> all = new ArrayList<>();
		if (visible != null) all.addAll(visible);
		if (invisible != null) all.addAll(invisible);
		return all;
	}

	private static Object value(AnnotationNode annotation, String key) {
		if (annotation.values == null) return null;
		for (int i = 0; i < annotation.values.size(); i += 2) {
			if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
		}
		return null;
	}
}
