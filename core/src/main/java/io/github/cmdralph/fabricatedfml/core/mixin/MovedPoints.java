package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * Moves the points of a mod's mixins to the game's calls. Some of the game's methods stay as they are although the platform
 * changes them, as a mixin of Fabric's goes by a call the platform gives other arguments. A mod's mixin that names the
 * platform's call then finds nothing. Where it only says at which place its code goes, the game's call in that place does as
 * well. A handler that gets the call's arguments or makes the call itself would need the platform's, so it stays.
 */
public final class MovedPoints {
	private static final String AT = Annotations.INJECTION_PACKAGE + "At;";
	/** Real mods have a class or two. Past this many bytes a jar keeps its points where they are. */
	private static final int MAX_MOVED = 4 << 20;

	private final ChangedCalls calls;
	private final Set<String> changed = new HashSet<>();
	private final Map<String, byte[]> moved = new TreeMap<>();
	private final Budget budget = new Budget();
	private int size;

	/** For the mixins of one jar. */
	public MovedPoints(ChangedCalls calls) {
		this.calls = calls;
		calls.methods().keySet().forEach(method -> changed.add(method.substring(0, method.indexOf('#'))));
	}

	/** The mixin classes that go before the mod's own, by their entries. */
	public Map<String, byte[]> moved() {
		return Collections.unmodifiableMap(moved);
	}

	/**
	 * A mod's mixin class with its points moved.
	 *
	 * @param data  the class file, or null
	 * @param world what it is mixed into
	 * @return {@code data} itself where nothing has to move
	 */
	public byte[] in(String mixin, byte[] data, ClassIndex world) {
		if (data == null || changed.isEmpty()) return data;
		String entry = mixin + ".class";
		if (moved.containsKey(entry)) return moved.get(entry);
		ClassBytesSource own = name -> data;
		ClassNode node = own.readNode(mixin, 0);
		if (node == null) return data;
		try {
			if (!move(node, world)) return data;
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			byte[] written = writer.toByteArray();
			size += written.length;
			if (size > MAX_MOVED) return data;
			moved.put(entry, written);
			return written;
		} catch (RuntimeException | StackOverflowError e) {
			// It is damaged, or takes too long to look at: the check says so.
			return data;
		}
	}

	private boolean move(ClassNode mixin, ClassIndex world) {
		Set<String> targets = targets(mixin);
		// One that has the platform's call keeps the point there for all.
		if (targets.isEmpty() || !changed.containsAll(targets)) return false;
		List<ClassNode> classes = targets.stream().map(world::readNode).toList();
		if (classes.contains(null)) return false;
		List<AnnotationNode> all = new ArrayList<>();
		Map<AnnotationNode, String> places = new IdentityHashMap<>();
		for (MethodNode handler : mixin.methods) {
			AnnotationNode injector = InjectorType.annotation(handler);
			if (injector == null) continue;
			points(injector, all);
			for (AnnotationNode point : places(injector)) {
				String game = game(point, Annotations.strings(injector, "method"), classes);
				if (game != null) places.put(point, game);
			}
		}
		// Where the mod has a point at the game's call too, that one is for a game without the platform's.
		places.values().removeIf(game -> all.stream().anyMatch(point -> names(point, Set.of(game))));
		places.forEach((point, game) -> point.values.set(point.values.indexOf("target") + 1, game));
		return !places.isEmpty();
	}

	private static Set<String> targets(ClassNode mixin) {
		Set<String> targets = new HashSet<>();
		AnnotationNode annotation = Annotations.mixin(mixin, "Mixin");
		for (Object value : Annotations.list(annotation, "value")) {
			if (value instanceof Type type && type.getSort() == Type.OBJECT) targets.add(type.getInternalName());
		}
		Annotations.strings(annotation, "targets").forEach(target -> targets.add(MixinClass.className(target)));
		return targets;
	}

	/** The points of an injector that only say where: those of code that is put in between, and the ends of its slices. */
	private static List<AnnotationNode> places(AnnotationNode injector) {
		List<AnnotationNode> places = new ArrayList<>();
		InjectorType type = InjectorType.of(injector);
		if (type == InjectorType.INJECT || type == InjectorType.MODIFY_VARIABLE) places.addAll(Annotations.annotations(injector, "at"));
		for (AnnotationNode slice : Annotations.annotations(injector, "slice")) {
			places.addAll(Annotations.annotations(slice, "from"));
			places.addAll(Annotations.annotations(slice, "to"));
		}
		// Counted in instructions, a place is another one where the arguments are others.
		places.removeIf(point -> Annotations.constant(point, "shift", "").equals("BY"));
		return places;
	}

	/** Every {@code @At} in an annotation, however deep. */
	private static void points(AnnotationNode annotation, List<AnnotationNode> points) {
		if (annotation.desc.equals(AT)) points.add(annotation);
		if (annotation.values == null) return;
		for (int i = 1; i < annotation.values.size(); i += 2) {
			for (Object value : annotation.values.get(i) instanceof List<?> list ? list : List.of(annotation.values.get(i))) {
				if (value instanceof AnnotationNode nested) points(nested, points);
			}
		}
	}

	/** The game's call that a point has to name in every method its handler goes into, or null. */
	private String game(AnnotationNode point, List<String> selectors, List<ClassNode> targets) {
		if (!Annotations.string(point, "value", "").startsWith("INVOKE")) return null;
		String found = null;
		for (ClassNode target : targets) {
			boolean any = false;
			for (MethodNode method : target.methods) {
				if (selectors.stream().noneMatch(selector -> matches(selector, target.name, method.name, method.desc))) continue;
				String game = game(point, target.name + "#" + method.name + method.desc, method);
				if (game == null || found != null && !found.equals(game)) return null;
				found = game;
				any = true;
			}
			if (!any) return null;
		}
		return found;
	}

	private String game(AnnotationNode point, String key, MethodNode method) {
		Map<String, String> changed = calls.methods().getOrDefault(key, Map.of());
		if (changed.isEmpty()) return null;
		Set<String> there = new HashSet<>();
		budget.spend(method.instructions.size());
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) there.add("L" + call.owner + ";" + call.name + call.desc);
		}
		if (names(point, there)) return null;
		List<String> games = changed.entrySet().stream().filter(call -> there.contains(call.getValue()) && names(point, Set.of(call.getKey())))
				.map(Map.Entry::getValue).toList();
		return games.size() == 1 ? games.get(0) : null;
	}

	/** Whether a point names one of these calls. */
	private boolean names(AnnotationNode point, Set<String> calls) {
		String target = Annotations.string(point, "target", "");
		return !target.isEmpty() && calls.stream().anyMatch(call -> {
			int name = call.indexOf(';') + 1;
			int desc = call.indexOf('(');
			return matches(target, call.substring(1, name - 1), call.substring(name, desc), call.substring(desc));
		});
	}

	private boolean matches(String written, String owner, String name, String desc) {
		Selector selector = Selector.parse(written, true, budget);
		return selector != null && selector.matches(owner, name, desc, budget);
	}
}
