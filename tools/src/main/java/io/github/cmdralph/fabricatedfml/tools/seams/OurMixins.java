package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Which hooks our runtime library already calls: in its mixins, by the class they target, or in a generated method. */
final class OurMixins {
	private static final String OURS = "io/github/cmdralph/fabricatedfml/";
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

	enum Status {
		DONE, GENERATED, OPEN;

		String label() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	private final Game game;
	private final Map<String, byte[]> runtime;
	/** Hooks by the class a hand-written mixin targets. */
	private final Map<String, Set<String>> byHand = new HashMap<>();
	/** Hooks of a generated mixin, by its target and the method they are part of; {@code <init>} for every initialiser. */
	private final Map<String, Set<String>> generated = new HashMap<>();
	/** The methods the build makes the platform's whole, as {@code class#name(args)ret}. */
	private final Set<String> recipes = new HashSet<>();

	/** The packages of the hand-written mixins and of the generated ones. */
	private final String byHandPackage;
	private final String membersPackage;

	private OurMixins(Game game, Map<String, byte[]> runtime) {
		this.byHandPackage = OURS + game.vocabulary.module() + "/mixin/";
		this.membersPackage = OURS + game.vocabulary.module() + "/members/";
		this.game = game;
		this.runtime = runtime;
	}

	/**
	 * @param runtime our runtime library's files; empty when there is none
	 * @param listing the methods with generated hooks; with neither, every hook is open
	 */
	static OurMixins read(Game game, Map<String, byte[]> runtime, Listing listing) {
		OurMixins mixins = new OurMixins(game, runtime);
		listing.methods().forEach(method -> mixins.recipes.add(method.at()));
		runtime.forEach((path, bytes) -> {
			if (path.endsWith(".class") && (path.startsWith(mixins.byHandPackage) || path.startsWith(mixins.membersPackage))) {
				mixins.add(node(bytes));
			}
		});
		return mixins;
	}

	Status status(HookPoint point) {
		String hook = point.hook().toString();
		if (byHand.getOrDefault(point.owner(), Set.of()).contains(hook)) return Status.DONE;
		if (recipes.contains(point.at())) return Status.GENERATED;
		String method = point.method().startsWith("<") ? point.owner() + "#<init>" : point.owner() + "#" + point.method();
		return generated.getOrDefault(method, Set.of()).contains(hook) ? Status.GENERATED : Status.OPEN;
	}

	private void add(ClassNode mixin) {
		for (String target : targets(mixin)) {
			for (MethodNode method : mixin.methods) {
				Set<String> hooks;
				if (mixin.name.startsWith(byHandPackage)) {
					hooks = byHand.computeIfAbsent(target, name -> new HashSet<>());
				} else {
					// An injection is how a generated mixin sets a field at a constructor's end.
					boolean initialiser = method.name.startsWith("<") || method.visibleAnnotations != null;
					String key = target + "#" + (initialiser ? "<init>" : method.name + method.desc);
					hooks = generated.computeIfAbsent(key, name -> new HashSet<>());
				}
				calls(mixin, method, target, hooks, new HashSet<>());
			}
		}
	}

	/** What a method uses, and what our own classes that it calls use. */
	private void calls(ClassNode owner, MethodNode method, String target, Set<String> hooks, Set<String> seen) {
		for (Ref ref : Refs.of(owner, method, name -> null)) {
			if (!ref.owner().startsWith(OURS)) {
				hooks.add(game.canonical(ref).toString());
				continue;
			}
			if (ref.owner().equals(owner.name)) {
				// A shadow, or the mixin's own: the target has it once it is applied.
				hooks.add(game.canonical(new Ref(ref.opcode(), target, ref.name(), ref.desc())).toString());
				continue;
			}
			byte[] bytes = runtime.get(ref.owner() + ".class");
			if (bytes == null || !ref.isMethod() || !seen.add(ref.toString())) continue;
			ClassNode helper = node(bytes);
			for (MethodNode called : helper.methods) {
				if (called.name.equals(ref.name()) && called.desc.equals(ref.desc())) calls(helper, called, target, hooks, seen);
			}
		}
	}

	private static List<String> targets(ClassNode mixin) {
		List<String> targets = new ArrayList<>();
		List<AnnotationNode> annotations = new ArrayList<>();
		if (mixin.invisibleAnnotations != null) annotations.addAll(mixin.invisibleAnnotations);
		if (mixin.visibleAnnotations != null) annotations.addAll(mixin.visibleAnnotations);
		for (AnnotationNode annotation : annotations) {
			if (!annotation.desc.equals(MIXIN) || annotation.values == null) continue;
			for (int i = 0; i < annotation.values.size(); i += 2) {
				if (!(annotation.values.get(i + 1) instanceof List<?> values)) continue;
				for (Object value : values) {
					if (value instanceof Type type) targets.add(type.getInternalName());
					else if (value instanceof String name) targets.add(name.replace('.', '/'));
				}
			}
		}
		return targets;
	}

	private static ClassNode node(byte[] bytes) {
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
		return node;
	}
}
