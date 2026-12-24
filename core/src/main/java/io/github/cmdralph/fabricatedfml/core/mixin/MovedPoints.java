package io.github.cmdralph.fabricatedfml.core.mixin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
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
 * well. A handler that gets the call's arguments or makes the call itself would need the platform's, so it stays, as does one
 * that takes a variable by its number, which may be another one there. So does one that says it may find nothing: the mod is
 * ready for that, perhaps with another handler. Where only the config leaves that open, the handler is moved.
 */
public final class MovedPoints {
	private static final String AT = Annotations.INJECTION_PACKAGE + "At;";
	/** Real mods have a class or two. Past this many bytes a jar keeps its points where they are. */
	private static final int MAX_MOVED = 4 << 20;

	/** The changed methods of each of the game's classes: the platform's calls in it, each with the game's, by name and descriptor. */
	private final Map<String, Map<String, Map<String, String>>> changed = new HashMap<>();
	private final Map<String, byte[]> moved = new TreeMap<>();
	private final Budget budget = new Budget();
	/** What the strings in the jar's annotations stand for. */
	private References references = References.NONE;

	/** For the mixins of one jar. */
	public MovedPoints(ChangedCalls calls) {
		calls.methods().forEach((method, pairs) -> {
			int name = method.indexOf('#');
			changed.computeIfAbsent(method.substring(0, name), type -> new HashMap<>()).put(method.substring(name + 1), pairs);
		});
	}

	/** The mixin classes that go before the mod's own, by their entries. */
	public Map<String, byte[]> moved() {
		return Collections.unmodifiableMap(moved);
	}

	/**
	 * Moves what can be moved.
	 *
	 * @param mixins     all that the mod's configs list: whether one can be moved depends on the others
	 * @param classes    the mod's own
	 * @param world      what they are mixed into
	 * @param references what the strings in their annotations stand for
	 */
	public void move(Collection<String> mixins, ClassBytesSource classes, ClassIndex world, References references) {
		if (changed.isEmpty()) return;
		this.references = references;
		Set<String> known = new HashSet<>();
		List<String> candidates = new ArrayList<>();
		int size = 0;
		try {
			for (String mixin : mixins) {
				budget.spend(1);
				ClassNode node = classes.readNode(mixin, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
				// One that is there and can't be read may have a point at the game's call.
				if (node == null && classes.contains(mixin)) return;
				if (node != null && isCandidate(node, known)) candidates.add(mixin);
			}
			for (String mixin : candidates) {
				byte[] written = moved(mixin, classes, known, world);
				if (written == null) continue;
				size += written.length;
				if (size > MAX_MOVED) return;
				moved.put(mixin + ".class", written);
			}
		} catch (Budget.Exhausted | IOException e) {
			// The points of the rest stay where they are, and the check finds nothing there.
		}
	}

	/** Whether a mixin has points in changed methods. Also notes which of the game's calls it goes by. */
	private boolean isCandidate(ClassNode node, Set<String> known) {
		try {
			boolean any = false;
			for (String target : targets(node)) {
				Map<String, Map<String, String>> methods = changed.get(target);
				if (methods == null) continue;
				any = true;
				for (MethodNode handler : node.methods) {
					AnnotationNode injector = InjectorType.annotation(handler);
					if (injector != null) note(node.name, target, methods, injector, known);
				}
			}
			return any;
		} catch (Budget.Exhausted e) {
			throw e;
		} catch (RuntimeException | StackOverflowError e) {
			// It is damaged: the check says so.
			return false;
		}
	}

	/** Notes the game's calls that an injector names and that aren't the platform's too. */
	private void note(String mixin, String target, Map<String, Map<String, String>> methods, AnnotationNode injector, Set<String> known) {
		List<AnnotationNode> points = new ArrayList<>();
		points(injector, points);
		List<Selector> named = points.stream().map(point -> named(mixin, point)).filter(Objects::nonNull).toList();
		if (named.isEmpty()) return;
		List<Selector> selectors = selectors(mixin, injector);
		methods.forEach((method, pairs) -> {
			if (!isIn(selectors, target, method)) return;
			pairs.forEach((platforms, games) -> {
				if (named.stream().anyMatch(point -> names(point, games) && !names(point, platforms))) known.add(place(target, method, games));
			});
		});
	}

	private static String place(String target, String method, String games) {
		return target + "#" + method + " " + games;
	}

	/** A mixin class with its points moved, or null where nothing has to. */
	private byte[] moved(String mixin, ClassBytesSource classes, Set<String> known, ClassIndex world) {
		ClassNode node = classes.readNode(mixin, 0);
		if (node == null) return null;
		try {
			if (!move(node, known, world)) return null;
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			return writer.toByteArray();
		} catch (Budget.Exhausted e) {
			throw e;
		} catch (RuntimeException | StackOverflowError e) {
			return null;
		}
	}

	private boolean move(ClassNode mixin, Set<String> known, ClassIndex world) {
		Set<String> targets = targets(mixin);
		// One that has the platform's call keeps the point there for all.
		if (!changed.keySet().containsAll(targets)) return false;
		List<ClassNode> classes = targets.stream().map(world::readNode).toList();
		if (classes.contains(null)) return false;
		Map<AnnotationNode, String> places = new IdentityHashMap<>();
		for (MethodNode handler : mixin.methods) {
			AnnotationNode injector = InjectorType.annotation(handler);
			if (injector == null || mayFindNothing(handler, injector)) continue;
			List<Selector> selectors = selectors(mixin.name, injector);
			if (isPutBetween(injector)) {
				Handler between = new Handler(mixin.name, handler, injector);
				for (AnnotationNode point : Annotations.annotations(injector, "at")) place(mixin.name, point, between, selectors, classes, known, places);
			}
			for (AnnotationNode slice : Annotations.annotations(injector, "slice")) {
				for (AnnotationNode point : Annotations.annotations(slice, "from")) place(mixin.name, point, null, selectors, classes, known, places);
				for (AnnotationNode point : Annotations.annotations(slice, "to")) place(mixin.name, point, null, selectors, classes, known, places);
			}
		}
		places.forEach((point, game) -> Annotations.set(point, "target", game));
		return !places.isEmpty();
	}

	private static boolean mayFindNothing(MethodNode handler, AnnotationNode injector) {
		return Annotations.number(injector, "require", -1) == 0 || Annotations.mixin(handler, "injection/Group") != null;
	}

	private Set<String> targets(ClassNode mixin) {
		Set<String> targets = new HashSet<>();
		AnnotationNode annotation = Annotations.mixin(mixin, "Mixin");
		for (Object value : Annotations.list(annotation, "value")) {
			if (value instanceof Type type && type.getSort() == Type.OBJECT) targets.add(type.getInternalName());
		}
		Annotations.strings(annotation, "targets").forEach(target -> targets.add(MixinClass.className(references.resolve(mixin.name, target))));
		return targets;
	}

	/** Whether an injector's points only say where its code goes, as the ends of every slice do. */
	private static boolean isPutBetween(AnnotationNode injector) {
		InjectorType type = InjectorType.of(injector);
		return type == InjectorType.INJECT || type == InjectorType.MODIFY_VARIABLE;
	}

	/** Every {@code @At} in an annotation, however deep. */
	private void points(AnnotationNode annotation, List<AnnotationNode> points) {
		budget.spend(1);
		if (annotation.desc.equals(AT)) points.add(annotation);
		if (annotation.values == null) return;
		for (int i = 1; i < annotation.values.size(); i += 2) {
			for (Object value : annotation.values.get(i) instanceof List<?> list ? list : List.of(annotation.values.get(i))) {
				if (value instanceof AnnotationNode nested) points(nested, points);
			}
		}
	}

	private record Handler(String mixin, MethodNode method, AnnotationNode injector) {
		/** Whether it finds the same variables wherever a place is: only an argument and a name are the same in both versions. */
		boolean keepsItsVariables(String target, MethodNode into) {
			LocalWant changed = LocalWant.changed(mixin, target, method, injector);
			return Stream.concat(Stream.ofNullable(changed), LocalWant.of(mixin, target, method, injector, into).stream())
					.allMatch(want -> want.isArgsOnly() || want.goesByName());
		}
	}

	/** @param handler whose code goes there; null for the end of a slice */
	private void place(String mixin, AnnotationNode point, Handler handler, List<Selector> selectors, List<ClassNode> targets, Set<String> known,
			Map<AnnotationNode, String> places) {
		budget.spend(1);
		// Counted in instructions, a place is another one where the arguments are others.
		if (!Annotations.string(point, "value", "").startsWith("INVOKE") || Annotations.constant(point, "shift", "").equals("BY")) return;
		Selector named = named(mixin, point);
		String game = named == null ? null : game(named, handler, selectors, targets, known);
		if (game != null) places.put(point, game);
	}

	/** The game's call that a point has to name in every method its handler goes into, or null. */
	private String game(Selector named, Handler handler, List<Selector> selectors, List<ClassNode> targets, Set<String> known) {
		String found = null;
		for (ClassNode target : targets) {
			boolean any = false;
			for (MethodNode method : target.methods) {
				if (!isIn(selectors, target.name, method.name + method.desc)) continue;
				if (handler != null && !handler.keepsItsVariables(target.name, method)) return null;
				String game = game(named, target.name, method, known);
				if (game == null || found != null && !found.equals(game)) return null;
				found = game;
				any = true;
			}
			if (!any) return null;
		}
		return found;
	}

	private String game(Selector named, String target, MethodNode method, Set<String> known) {
		Map<String, String> pairs = changed.get(target).getOrDefault(method.name + method.desc, Map.of());
		if (pairs.isEmpty()) return null;
		Set<String> there = new HashSet<>();
		budget.spend(method.instructions.size());
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) there.add("L" + call.owner + ";" + call.name + call.desc);
		}
		if (there.stream().anyMatch(call -> names(named, call))) return null;
		List<String> games = pairs.entrySet().stream().filter(pair -> there.contains(pair.getValue()) && names(named, pair.getKey()))
				.map(Map.Entry::getValue).toList();
		// A mod with a point at the game's call too has that one for a game without the platform's.
		return games.size() == 1 && !known.contains(place(target, method.name + method.desc, games.get(0))) ? games.get(0) : null;
	}

	/** What a point names, or null for one that names nothing. */
	private Selector named(String mixin, AnnotationNode point) {
		String target = Annotations.string(point, "target", "");
		return target.isEmpty() ? null : Selector.parse(references.resolve(mixin, target), true, budget);
	}

	private boolean names(Selector point, String call) {
		int name = call.indexOf(';') + 1;
		int desc = call.indexOf('(');
		return point.matches(call.substring(1, name - 1), call.substring(name, desc), call.substring(desc), budget);
	}

	/** The methods an injector says it goes into. */
	private List<Selector> selectors(String mixin, AnnotationNode injector) {
		return Annotations.strings(injector, "method").stream().map(selector -> Selector.parse(references.resolve(mixin, selector), true, budget))
				.filter(Objects::nonNull).toList();
	}

	private boolean isIn(List<Selector> selectors, String target, String method) {
		budget.spend(1L + selectors.size());
		int desc = method.indexOf('(');
		return selectors.stream().anyMatch(selector -> selector.matches(target, method.substring(0, desc), method.substring(desc), budget));
	}
}
