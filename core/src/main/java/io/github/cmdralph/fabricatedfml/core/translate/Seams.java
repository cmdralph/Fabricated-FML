package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.tree.AbstractInsnNode;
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
 * it, through that class or one below) or an override ({@code name(args)ret}: a class of the mod declares such a method). A seam without triggers is
 * always there, since the platform's own code needs it.
 */
public final class Seams {
	private static final int MAX_SUPERTYPES = 1024;

	/** @param configs the mixin configs that make up the seam */
	public record Seam(String id, List<String> configs, List<String> triggers) {
		public Seam {
			configs = List.copyOf(configs);
			triggers = List.copyOf(triggers);
		}
	}

	private final List<Seam> all;
	private final Set<String> triggers = new TreeSet<>();
	/** The owners of the triggers that are members, by the member's name. */
	private final Map<String, List<String>> owners = new HashMap<>();

	private Seams(List<Seam> all) {
		this.all = List.copyOf(all);
		for (Seam seam : all) triggers.addAll(seam.triggers());
		for (String trigger : triggers) {
			int dot = trigger.indexOf('.');
			if (dot >= 0) owners.computeIfAbsent(trigger.substring(dot + 1), name -> new ArrayList<>()).add(trigger.substring(0, dot));
		}
	}

	public static Seams parse(String text) throws JsonException {
		if (!(Json.parseObject(text).get("seams") instanceof List<?> list)) throw new JsonException("The seam file lists no seams");
		List<Seam> seams = new ArrayList<>();
		for (Object one : list) {
			if (!(one instanceof Map<?, ?> seam) || !(seam.get("id") instanceof String id)) throw new JsonException("A seam has no id");
			seams.add(new Seam(id, strings(seam.get("configs")), strings(seam.get("triggers"))));
		}
		return new Seams(seams);
	}

	private static List<String> strings(Object value) {
		List<String> result = new ArrayList<>();
		if (value instanceof List<?> list) list.forEach(one -> result.add(String.valueOf(one)));
		return result;
	}

	public List<Seam> all() {
		return all;
	}

	/** The seams to load when the installed mods hit these triggers. */
	public List<Seam> needed(Collection<String> hit) {
		return all.stream().filter(seam -> seam.triggers().isEmpty() || seam.triggers().stream().anyMatch(hit::contains)).toList();
	}

	/**
	 * Adds the triggers a class hits to {@code hit}.
	 *
	 * @param world tells which class is below which
	 */
	public void collect(ClassNode node, ClassIndex world, Set<String> hit) {
		for (MethodNode method : node.methods) {
			add(method.name + method.desc, hit);
			// A listener names its event in its descriptor only, if it never uses it.
			for (String type : types(method.desc)) add(type, hit);
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call) {
					member(call.owner, call.name, world, hit);
				} else if (insn instanceof FieldInsnNode field) {
					member(field.owner, field.name, world, hit);
				} else if (insn instanceof TypeInsnNode type) {
					add(type.desc, hit);
				} else if (insn instanceof LdcInsnNode constant && constant.cst instanceof org.objectweb.asm.Type type) {
					for (String name : types(type.getDescriptor())) add(name, hit);
				} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
					for (Object argument : dynamic.bsmArgs) {
						if (argument instanceof org.objectweb.asm.Handle handle) {
							member(handle.getOwner(), handle.getName(), world, hit);
							for (String name : types(handle.getDesc())) add(name, hit);
						}
					}
				}
			}
		}
	}

	private void member(String owner, String name, ClassIndex world, Set<String> hit) {
		add(owner, hit);
		for (String declarer : owners.getOrDefault(name, List.of())) {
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
			if (info.superName() != null && seen.add(info.superName())) queue.add(info.superName());
			for (String each : info.ownInterfaces()) {
				if (seen.size() == MAX_SUPERTYPES) return true;
				if (seen.add(each)) queue.add(each);
			}
		}
		ClassIndex.Given given = world.given(found, seen);
		return given.isCut() || given.interfaces().containsKey(above);
	}

	private void add(String trigger, Set<String> hit) {
		if (triggers.contains(trigger)) hit.add(trigger);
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
