package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;

/** Lists every difference between the classes of vanilla Minecraft and the platform's patched ones. */
public final class Coverage {
	private static final String PLATFORM = "net/neoforged/";
	private static final int CLASS_ACCESS = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL
			| Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE | Opcodes.ACC_ENUM;
	private static final int MEMBER_ACCESS = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC
			| Opcodes.ACC_FINAL | Opcodes.ACC_ABSTRACT;

	/** @param classes how many classes both builds have */
	record Result(int classes, List<Change> changes) {
	}

	private Coverage() {
	}

	static void run(Options options) throws IOException {
		Result result = compare(Jars.read(options.paths("vanilla")), Jars.read(List.of(options.path("patched"))));
		if (options.has("patches")) {
			Path patches = options.path("patches");
			result = markRecompiled(result, name -> Files.exists(patches.resolve(NestedClasses.outer(name) + ".java.patch")));
		}
		write(options.path("out"), Json.write(json(result), true));
		if (options.has("markdown")) write(options.path("markdown"), CoverageSummary.toMarkdown(result));
		System.out.println("Coverage: " + totals(result));
	}

	static void write(Path file, String text) throws IOException {
		if (file.toAbsolutePath().getParent() != null) Files.createDirectories(file.toAbsolutePath().getParent());
		Files.writeString(file, text);
	}

	static Result compare(Map<String, byte[]> vanilla, Map<String, byte[]> patched) {
		Map<String, byte[]> aligned = NestedClasses.align(vanilla, patched);
		Set<String> paths = new TreeSet<>(vanilla.keySet());
		paths.addAll(aligned.keySet());
		List<Change> changes = new ArrayList<>();
		int classes = 0;
		for (String path : paths) {
			if (!path.endsWith(".class")) continue;
			byte[] before = vanilla.get(path);
			byte[] after = aligned.get(path);
			ClassNode old = before == null ? null : NestedClasses.node(before, 0);
			ClassNode now = after == null ? null : NestedClasses.node(after, 0);
			// A switch table is the compiler's own; the switch that reads it is compared where it is.
			if (NestedClasses.isSwitchMap(old != null ? old : now)) continue;
			String name = path.substring(0, path.length() - 6);
			if (old == null) changes.add(Change.of(name, Change.Kind.CLASS_ADDED));
			else if (now == null) changes.add(Change.of(name, Change.Kind.CLASS_REMOVED));
			else {
				classes++;
				compare(old, now, changes);
			}
		}
		changes.sort(Comparator.comparing(Change::owner).thenComparing(Change::key).thenComparing(Change::kind)
				.thenComparing(change -> String.valueOf(change.patched())));
		return new Result(classes, changes);
	}

	/**
	 * Sets apart the changed code that comes from compiling again: in a source file the platform doesn't patch, and calling
	 * nothing of the platform's.
	 *
	 * @param patchedSource whether the platform patches the source file of a class
	 */
	static Result markRecompiled(Result result, Predicate<String> patchedSource) {
		return new Result(result.classes(), result.changes().stream().map(change -> change.kind() == Change.Kind.METHOD_CODE
				&& change.hooks().isEmpty() && !patchedSource.test(change.owner()) ? Change.of(change.key(), Change.Kind.METHOD_RECOMPILED) : change)
				.toList());
	}

	private static void compare(ClassNode old, ClassNode now, List<Change> changes) {
		String name = old.name;
		if (!String.valueOf(old.superName).equals(String.valueOf(now.superName))) {
			changes.add(new Change(name, Change.Kind.SUPERCLASS, old.superName, now.superName, List.of()));
		}
		for (String type : now.interfaces) {
			if (!old.interfaces.contains(type)) changes.add(new Change(name, Change.Kind.INTERFACE_ADDED, null, type, List.of()));
		}
		for (String type : old.interfaces) {
			if (!now.interfaces.contains(type)) changes.add(new Change(name, Change.Kind.INTERFACE_REMOVED, type, null, List.of()));
		}
		access(name, Change.Kind.CLASS_ACCESS, old.access & CLASS_ACCESS, now.access & CLASS_ACCESS, changes);
		fields(old, now, changes);
		methods(old, now, changes);
	}

	private static void access(String key, Change.Kind kind, int before, int after, List<Change> changes) {
		if (before != after) changes.add(new Change(key, kind, Modifier.toString(before), Modifier.toString(after), List.of()));
	}

	private static void fields(ClassNode old, ClassNode now, List<Change> changes) {
		Map<String, FieldNode> before = new LinkedHashMap<>();
		for (FieldNode field : old.fields) {
			if ((field.access & Opcodes.ACC_SYNTHETIC) == 0) before.put(field.name + ":" + field.desc, field);
		}
		for (FieldNode field : now.fields) {
			if ((field.access & Opcodes.ACC_SYNTHETIC) != 0) continue;
			String member = field.name + ":" + field.desc;
			FieldNode original = before.remove(member);
			if (original == null) changes.add(Change.of(old.name + "#" + member, Change.Kind.FIELD_ADDED));
			else access(old.name + "#" + member, Change.Kind.FIELD_ACCESS, original.access & MEMBER_ACCESS, field.access & MEMBER_ACCESS, changes);
		}
		before.keySet().forEach(member -> changes.add(Change.of(old.name + "#" + member, Change.Kind.FIELD_REMOVED)));
	}

	private static void methods(ClassNode old, ClassNode now, List<Change> changes) {
		Map<String, MethodNode> before = new LinkedHashMap<>();
		// Bridges and lambdas are the compiler's; a lambda is compared as part of the method that makes it.
		for (MethodNode method : old.methods) {
			if ((method.access & Opcodes.ACC_SYNTHETIC) == 0) before.put(method.name + method.desc, method);
		}
		for (MethodNode method : now.methods) {
			if ((method.access & Opcodes.ACC_SYNTHETIC) != 0) continue;
			String key = old.name + "#" + method.name + method.desc;
			MethodNode original = before.remove(method.name + method.desc);
			if (original == null) {
				changes.add(Change.of(key, Change.Kind.METHOD_ADDED));
				continue;
			}
			access(key, Change.Kind.METHOD_ACCESS, original.access & MEMBER_ACCESS, method.access & MEMBER_ACCESS, changes);
			if (!CanonicalCode.of(old, original).equals(CanonicalCode.of(now, method))) {
				changes.add(new Change(key, Change.Kind.METHOD_CODE, null, null, hooks(now, method)));
			}
		}
		before.keySet().forEach(member -> changes.add(Change.of(old.name + "#" + member, Change.Kind.METHOD_REMOVED)));
	}

	/** The calls into the platform that a method and its lambdas make, as {@code owner.name(args)ret}. */
	static List<String> hooks(ClassNode owner, MethodNode method) {
		Set<String> hooks = new TreeSet<>();
		hooks(owner, method, hooks, new HashSet<>());
		return List.copyOf(hooks);
	}

	private static void hooks(ClassNode owner, MethodNode method, Set<String> hooks, Set<MethodNode> seen) {
		if (!seen.add(method)) return;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call && call.owner.startsWith(PLATFORM)) hooks.add(call.owner + "." + call.name + call.desc);
			if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
			for (Object argument : dynamic.bsmArgs) {
				if (!(argument instanceof Handle handle)) continue;
				MethodNode lambda = CanonicalCode.lambda(owner, handle);
				if (lambda != null) hooks(owner, lambda, hooks, seen);
				else if (handle.getOwner().startsWith(PLATFORM)) hooks.add(handle.getOwner() + "." + handle.getName() + handle.getDesc());
			}
		}
	}

	static Map<String, Integer> totals(Result result) {
		Map<String, Integer> totals = new LinkedHashMap<>();
		totals.put("classes-compared", result.classes());
		totals.put("classes-changed", (int) result.changes().stream()
				.filter(change -> change.kind() != Change.Kind.CLASS_ADDED && change.kind() != Change.Kind.CLASS_REMOVED)
				.map(Change::owner).distinct().count());
		for (Change.Kind kind : Change.Kind.values()) {
			totals.put(kind.label(), (int) result.changes().stream().filter(change -> change.kind() == kind).count());
		}
		totals.put("methods-with-hooks", (int) result.changes().stream().filter(change -> !change.hooks().isEmpty()).count());
		return totals;
	}

	static Map<String, Object> json(Result result) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("totals", totals(result));
		Map<String, List<Object>> classes = new LinkedHashMap<>();
		result.changes().forEach(change -> classes.computeIfAbsent(change.owner(), name -> new ArrayList<>()).add(change.json()));
		json.put("classes", classes);
		return json;
	}
}
