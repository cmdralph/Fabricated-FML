package io.github.cmdralph.fabricatedfml.core.translate;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The seams of this build and what makes a mod need each.
 *
 * <p>A trigger is a class ({@code pkg/Event}: the mod's code names it), a member ({@code pkg/Owner.name}: the code uses
 * it, through that class or one below), an override ({@code name(args)ret}: a class of the mod declares such a method) or
 * files ({@link FileTriggers}). A seam without triggers is always there, since the platform's own code needs it. A
 * seam that changes methods is also needed where a mod has a mixin into one of their classes, which nothing has to write
 * as a trigger: it is noted as {@code @<class>}.
 *
 * <p>The generated seams are many, and only checking a mod or making the game's classes asks for them, so their file may
 * be left unread until then. Seams with mixin configs are never in it.
 */
public final class Seams {
	private static final int MAX_SUPERTYPES = 1024;
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	private static final String MIXED = "@";
	/** Longer than any name of the game's classes, and short enough to try its spellings. */
	private static final int MAX_CLASS_NAME = 512;

	/**
	 * @param configs the mixin configs that make up the seam
	 * @param methods the methods it changes, as {@code name(args)ret}, by class
	 */
	public record Seam(String id, List<String> configs, List<String> triggers, Map<String, Set<String>> methods) {
		public Seam {
			configs = List.copyOf(configs);
			triggers = List.copyOf(triggers);
			methods = Map.copyOf(methods);
		}
	}

	/** Everything that asks for more than the seams with configs. */
	private record Index(List<Seam> all, Set<String> triggers, Map<String, List<String>> owners, Set<String> changed, FileTriggers files) {
		/** @param owners the owners of the triggers that are members, by the member's name */
		static Index of(List<Seam> all) {
			Set<String> triggers = new HashSet<>();
			Map<String, List<String>> owners = new HashMap<>();
			Set<String> changed = new HashSet<>();
			for (Seam seam : all) {
				triggers.addAll(seam.triggers());
				changed.addAll(seam.methods().keySet());
			}
			for (String trigger : new TreeSet<>(triggers)) {
				int dot = trigger.indexOf('.');
				if (dot >= 0) owners.computeIfAbsent(trigger.substring(dot + 1), name -> new ArrayList<>()).add(trigger.substring(0, dot));
			}
			return new Index(List.copyOf(all), triggers, owners, changed, new FileTriggers(triggers));
		}
	}

	/** The seams of the files that are read at once. */
	private final List<Seam> read;
	/** The generated file, or null where there is none to read later. */
	private final Supplier<String> generated;
	private volatile Index index;

	private Seams(List<Seam> read, Supplier<String> generated) {
		this.read = List.copyOf(read);
		this.generated = generated;
	}

	/**
	 * The seams of several files together. Each lists its {@code seams}, and may list {@code triggers} once, which a seam
	 * then names by their place in that list.
	 */
	public static Seams parse(String... texts) throws JsonException {
		List<Seam> seams = new ArrayList<>();
		for (String text : texts) seams.addAll(seams(text));
		return new Seams(seams, null);
	}

	/**
	 * The seams of a file, and those of the generated one, which is read when first needed.
	 *
	 * @param generated the generated file's text
	 */
	public static Seams deferred(String text, Supplier<String> generated) throws JsonException {
		return new Seams(seams(text), generated);
	}

	private static List<Seam> seams(String text) throws JsonException {
		// Our own files, and the generated one is large.
		Map<String, Object> file = Json.parseObject(text, Integer.MAX_VALUE);
		if (!(file.get("seams") instanceof List<?> list)) throw new JsonException("The seam file lists no seams");
		List<String> table = strings(file.get("triggers"));
		List<Seam> seams = new ArrayList<>();
		for (Object one : list) {
			if (!(one instanceof Map<?, ?> seam) || !(seam.get("id") instanceof String id)) throw new JsonException("A seam has no id");
			seams.add(new Seam(id, strings(seam.get("configs")), triggers(seam.get("triggers"), table), methods(seam.get("methods"))));
		}
		return seams;
	}

	private Index index() {
		Index known = index;
		if (known != null) return known;
		synchronized (this) {
			if (index == null) index = Index.of(generated == null ? read : withGenerated());
			return index;
		}
	}

	private List<Seam> withGenerated() {
		List<Seam> all = new ArrayList<>(read);
		try {
			for (Seam seam : seams(generated.get())) {
				if (!seam.configs().isEmpty()) throw new IllegalStateException("The generated seam " + seam.id() + " lists mixin configs");
				all.add(seam);
			}
		} catch (JsonException e) {
			throw new IllegalStateException("The generated seams can't be read", e);
		}
		return all;
	}

	private static List<String> triggers(Object value, List<String> table) throws JsonException {
		List<String> result = new ArrayList<>();
		if (!(value instanceof List<?> list)) return result;
		for (Object one : list) {
			if (!(one instanceof BigDecimal number)) {
				result.add(String.valueOf(one));
				continue;
			}
			try {
				result.add(table.get(number.intValueExact()));
			} catch (ArithmeticException | IndexOutOfBoundsException e) {
				throw new JsonException("A seam names trigger " + number + ", which the file doesn't list");
			}
		}
		return result;
	}

	private static Map<String, Set<String>> methods(Object value) {
		Map<String, Set<String>> result = new LinkedHashMap<>();
		if (value instanceof Map<?, ?> map) {
			map.forEach((type, methods) -> result.put(String.valueOf(type), Collections.unmodifiableSet(new TreeSet<>(strings(methods)))));
		}
		return result;
	}

	private static List<String> strings(Object value) {
		List<String> result = new ArrayList<>();
		if (value instanceof List<?> list) list.forEach(one -> result.add(String.valueOf(one)));
		return result;
	}

	public List<Seam> all() {
		return index().all();
	}

	/** Every trigger: what hits them all needs every seam. */
	public Set<String> triggers() {
		return index().triggers();
	}

	/** The triggers that files hit. */
	public FileTriggers files() {
		return index().files();
	}

	/** The mixin configs of all seams. */
	public List<String> configs() {
		return read.stream().flatMap(seam -> seam.configs().stream()).toList();
	}

	/** The mixin configs to load when the installed mods hit these triggers. */
	public List<String> configs(Collection<String> hit) {
		return needed(read, hit).stream().flatMap(seam -> seam.configs().stream()).toList();
	}

	/** The seams to load when the installed mods hit these triggers. */
	public List<Seam> needed(Collection<String> hit) {
		return needed(index().all(), hit);
	}

	private static List<Seam> needed(List<Seam> seams, Collection<String> hit) {
		Set<String> found = new HashSet<>(hit);
		return seams.stream().filter(seam -> seam.triggers().isEmpty() || seam.triggers().stream().anyMatch(found::contains)
				|| seam.methods().keySet().stream().anyMatch(type -> found.contains(MIXED + type))).toList();
	}

	/** The methods the {@link #needed} seams change, by class; one that several list is in it once. */
	public Map<String, Set<String>> methods(Collection<String> hit) {
		Map<String, Set<String>> methods = new TreeMap<>();
		for (Seam seam : needed(hit)) seam.methods().forEach((type, some) -> methods.computeIfAbsent(type, key -> new TreeSet<>()).addAll(some));
		return methods;
	}

	/** The classes a mod has mixins into, as far as they are noted in what it hits. */
	public static Set<String> mixed(Collection<String> hit) {
		Set<String> types = new TreeSet<>();
		for (String one : hit) {
			if (one.startsWith(MIXED)) types.add(one.substring(MIXED.length()));
		}
		return types;
	}

	/** Notes that a mod has a mixin into a class, if a seam changes it or asks for that. The name may be written as mixins write names. */
	public void mixedInto(String target, Set<String> hit) {
		if (target.length() > MAX_CLASS_NAME) return;
		String name = target.strip();
		if (name.startsWith("L") && name.endsWith(";")) name = name.substring(1, name.length() - 1);
		name = name.replace('.', '/');
		Index known = index();
		// A class in another one may be written with a dot, like a package.
		while (!known.changed().contains(name) && !known.triggers().contains(MIXED + name)) {
			int slash = name.lastIndexOf('/');
			if (slash < 0) return;
			name = name.substring(0, slash) + '$' + name.substring(slash + 1);
		}
		hit.add(MIXED + name);
	}

	/**
	 * Adds the triggers a class hits to {@code hit}.
	 *
	 * @param world tells which class is below which
	 */
	public void collect(ClassNode node, ClassIndex world, Set<String> hit) {
		mixins(node, hit);
		// A class that only implements an interface never names it in its code.
		if (node.superName != null) add(node.superName, hit);
		for (String type : node.interfaces) add(type, hit);
		for (MethodNode method : node.methods) {
			add(method.name + method.desc, hit);
			// A listener names its event in its descriptor only, if it never uses it.
			for (String type : types(method.desc)) add(type, hit);
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call) {
					method(call.owner, call.name, call.desc, world, hit);
				} else if (insn instanceof FieldInsnNode field) {
					member(field.owner, field.name, world, hit);
				} else if (insn instanceof TypeInsnNode type) {
					add(type.desc, hit);
				} else if (insn instanceof LdcInsnNode constant && constant.cst instanceof Type type) {
					for (String name : types(type.getDescriptor())) add(name, hit);
				} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
					// A lambda has the interface's method without a method of that name.
					if (dynamic.bsmArgs.length > 0 && dynamic.bsmArgs[0] instanceof Type type && type.getSort() == Type.METHOD) {
						add(dynamic.name + type.getDescriptor(), hit);
					}
					for (Object argument : dynamic.bsmArgs) {
						if (argument instanceof org.objectweb.asm.Handle handle) {
							method(handle.getOwner(), handle.getName(), handle.getDesc(), world, hit);
							for (String name : types(handle.getDesc())) add(name, hit);
						}
					}
				}
			}
		}
	}

	/** What the {@code @Mixin} of a class names, by class or by name. */
	private void mixins(ClassNode node, Set<String> hit) {
		Stream.of(node.visibleAnnotations, node.invisibleAnnotations).filter(Objects::nonNull).flatMap(List::stream)
				.filter(annotation -> MIXIN.equals(annotation.desc)).forEach(annotation -> targets(annotation, hit));
	}

	private void targets(AnnotationNode mixin, Set<String> hit) {
		if (mixin.values == null) return;
		for (int i = 1; i < mixin.values.size(); i += 2) {
			if (!(mixin.values.get(i) instanceof List<?> list)) continue;
			for (Object target : list) {
				if (target instanceof Type type && type.getSort() == Type.OBJECT) mixedInto(type.getInternalName(), hit);
				else if (target instanceof String name) mixedInto(name, hit);
			}
		}
	}

	/** A constructor may also be told by its arguments: the platform adds some to classes whose own are used all over. */
	private void method(String owner, String name, String desc, ClassIndex world, Set<String> hit) {
		member(owner, name, world, hit);
		if (name.equals("<init>")) add(owner + "." + name + desc, hit);
	}

	private void member(String owner, String name, ClassIndex world, Set<String> hit) {
		add(owner, hit);
		for (String declarer : index().owners().getOrDefault(name, List.of())) {
			if (isBelow(owner, declarer, world)) hit.add(declarer + "." + name);
		}
	}

	/**
	 * Without recursion, and no further than real code goes: a jar may hold a chain of any length, or a circle. What lies
	 * past that counts as below, as a seam too many does less harm than one too few.
	 */
	private static boolean isBelow(String type, String above, ClassIndex world) {
		Set<String> seen = new HashSet<>(List.of(type));
		List<ClassIndex.ClassInfo> found = new ArrayList<>();
		Deque<String> queue = new ArrayDeque<>(List.of(type));
		while (!queue.isEmpty()) {
			String next = queue.poll();
			if (next.equals(above)) return true;
			ClassIndex.ClassInfo info = world.get(next);
			if (info == null) continue;
			found.add(info);
			for (String each : info.ownSupertypes()) {
				if (seen.size() == MAX_SUPERTYPES) return true;
				if (seen.add(each)) queue.add(each);
			}
		}
		ClassIndex.Given given = world.given(found, seen);
		return given.isCut() || given.interfaces().containsKey(above);
	}

	private void add(String trigger, Set<String> hit) {
		if (index().triggers().contains(trigger)) hit.add(trigger);
	}

	/** The class names in a descriptor. */
	private static List<String> types(String descriptor) {
		List<String> names = new ArrayList<>();
		for (int start = descriptor.indexOf('L'); start >= 0; start = descriptor.indexOf('L', start)) {
			int end = descriptor.indexOf(';', start);
			if (end < 0) break;
			names.add(descriptor.substring(start + 1, end));
			start = end;
		}
		return names;
	}
}
