package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.tools.NestedClasses;

/**
 * Finds the added fields that code on one side reads and no code writes, in some state of the hooks: they are null or zero
 * there. The code is the hooks, the added methods, the runtime library and our mixins; the game's own methods know nothing
 * of an added field.
 *
 * <p>A field of a class with a name that only constructors write which nothing calls, while the game's constructor stays, is
 * left to {@code UnfilledFields}, which the generator runs. An anonymous class's is looked at here: what it captures is
 * filled by the class around it.
 *
 * <p>An added constructor, private method or lambda counts only where something that counts calls it: the game's methods
 * that stay its own call the game's constructors, not the platform's. An added method that only mods call brings the hooks
 * that a mod's use of it brings.
 */
final class UnwrittenFields {
	/** What code is behind that is there in every launch with a mod of the platform's. */
	private static final String ALWAYS = "";
	/** What a mixin's code is behind, by its config, where that isn't always loaded. */
	private static final String MIXIN = "mixin:";
	private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";

	/**
	 * @param place   the method that reads it, as {@code class#name(args)ret}
	 * @param subject the field, as {@code class.name}
	 * @param states  when it is so, as {@link HookStates#where} says it
	 */
	record Read(String place, String subject, String problem, String states) {
	}

	/**
	 * A mixin of ours, as it goes into one class.
	 *
	 * @param config   its config, where that is not always loaded, else null
	 * @param priority where it goes among those of all mods: one with a smaller number goes in earlier
	 */
	record Mixin(ClassNode node, String target, String config, int priority) {
	}

	/** A method with its code, and what it is behind: a hook, {@link #ALWAYS} or a mixin's config. */
	private record Code(String place, MethodNode method, String gate) {
	}

	/** One use of an added field. */
	private record Site(String field, boolean isWrite, Code code) {
	}

	/** A call of an added method, which may name a class above or below the one that has it. */
	private record Call(String owner, Code from) {
	}

	private final HookedCode hooked;
	private final HookStates states;
	/** All hooks of the side, as {@code class#name(args)ret}. */
	private final Set<String> all;
	/** The added methods that run only where code calls them, by {@code class#name(args)ret}. */
	private final Set<String> hidden = new LinkedHashSet<>();
	/** The added methods that mods may call too, by the same. */
	private final Set<String> open = new LinkedHashSet<>();
	/** By {@code name(args)ret} of those, the calls of a method of that name. */
	private final Map<String, List<Call>> calls = new HashMap<>();
	private final List<Site> fields = new ArrayList<>();
	/** By method of {@link #hidden} and {@link #open}, the methods that call it. */
	private final Map<String, List<Code>> callers = new HashMap<>();
	/** By the same, what a write in it is behind: any of these is enough, and none says that it never runs. */
	private final Map<String, Set<String>> gates = new HashMap<>();
	/** By the same, what has to be there for a read in it: the hooks of any one of these. */
	private final Map<String, Set<Set<String>>> ways = new HashMap<>();

	private UnwrittenFields(HookedCode hooked, HookStates states, Set<String> all) {
		this.hooked = hooked;
		this.states = states;
		this.all = all;
	}

	/**
	 * @param library the runtime library's classes, without their frames
	 * @param mixins  our mixins of this side
	 * @param certain the hooks that are always there, as {@code class#name(args)ret}
	 * @param all     all hooks of this side, in the same form
	 */
	static List<Read> find(HookedCode hooked, List<ClassNode> library, List<Mixin> mixins, Set<String> certain, Set<String> all, HookStates states)
			throws IOException {
		UnwrittenFields found = new UnwrittenFields(hooked, states, all);
		found.sort();
		for (HookedCode.Unit unit : hooked.units()) {
			String gate = unit.isHook() && !certain.contains(unit.place()) ? unit.place() : ALWAYS;
			for (MethodNode method : unit.code()) found.read(new Code(unit.type() + "#" + method.name + method.desc, method, gate));
		}
		for (ClassNode node : library) {
			for (MethodNode method : node.methods) found.read(new Code(node.name + "#" + method.name + method.desc, method, ALWAYS));
		}
		for (Mixin mixin : mixins) found.read(mixin);
		found.follow();
		return found.judge(certain);
	}

	/** The classes of the runtime library, which {@link #find} takes for both sides. */
	static List<ClassNode> library(ClassFiles library) throws IOException {
		List<ClassNode> classes = new ArrayList<>();
		for (String path : library.paths()) {
			if (path.endsWith(".class")) classes.add(HookedCode.node(library.file(path)));
		}
		return classes;
	}

	/** Sorts out the added methods by who may call them, before any code is read. */
	private void sort() {
		for (HookedCode.Unit unit : hooked.units()) {
			for (MethodNode method : unit.code()) {
				String key = method.name + method.desc;
				// The JVM runs a class's initializer by itself.
				if (!hooked.isAdded(unit.type(), key) || method.name.equals("<clinit>")) continue;
				if (method.name.equals("<init>") || (method.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC)) != 0) {
					hidden.add(unit.type() + "#" + key);
				} else if (!unit.isHook()) {
					open.add(unit.type() + "#" + key);
					calls.put(key, new ArrayList<>());
				}
			}
		}
	}

	private void read(Mixin mixin) throws IOException {
		String gate = mixin.config() == null ? ALWAYS : MIXIN + mixin.config();
		for (MethodNode method : mixin.node().methods) {
			Code code = new Code(mixin.node().name + "#" + method.name + method.desc, method, gate);
			// What a mixin names of itself is what it shadows in its target.
			read(code, mixin.node().name, mixin.target());
			accessor(code, mixin.target());
		}
	}

	/** An accessor is the field's use itself: it has no code until Mixin gives it some. */
	private void accessor(Code code, String target) throws IOException {
		AnnotationNode accessor = null;
		for (List<AnnotationNode> annotations : Arrays.asList(code.method().visibleAnnotations, code.method().invisibleAnnotations)) {
			if (annotations == null) continue;
			for (AnnotationNode one : annotations) {
				if (one.desc.equals(ACCESSOR)) accessor = one;
			}
		}
		if (accessor == null) return;
		Type type = Type.getMethodType(code.method().desc);
		boolean isWrite = type.getArgumentTypes().length == 1;
		String desc = (isWrite ? type.getArgumentTypes()[0] : type.getReturnType()).getDescriptor();
		String name = accessor.values == null ? code.method().name.replaceFirst("^(get|set|is)", "") : (String) accessor.values.get(1);
		if (accessor.values == null && !name.isEmpty()) name = Character.toLowerCase(name.charAt(0)) + name.substring(1);
		String field = hooked.resolve(target, name, desc);
		if (field != null) fields.add(new Site(field, isWrite, code));
	}

	private void read(Code code) throws IOException {
		read(code, null, null);
	}

	private void read(Code code, String self, String target) throws IOException {
		for (AbstractInsnNode insn : code.method().instructions) {
			if (insn instanceof FieldInsnNode field) {
				boolean isWrite = field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC;
				use(code, field.owner.equals(self) ? target : field.owner, field.name, field.desc, isWrite);
			}
			for (Object constant : HookedCode.constants(insn)) {
				if (!(constant instanceof Handle handle) || handle.getDesc().startsWith("(")) continue;
				use(code, handle.getOwner(), handle.getName(), handle.getDesc(), handle.getTag() == Opcodes.H_PUTFIELD || handle.getTag() == Opcodes.H_PUTSTATIC);
			}
		}
		for (Handle call : HookedCode.calls(code.method())) {
			String key = call.getName() + call.getDesc();
			if (calls.containsKey(key)) calls.get(key).add(new Call(call.getOwner(), code));
			String place = call.getOwner() + "#" + key;
			if (hidden.contains(place) && !place.equals(code.place())) callers.computeIfAbsent(place, one -> new ArrayList<>()).add(code);
		}
	}

	private void use(Code code, String owner, String name, String desc, boolean isWrite) throws IOException {
		String field = hooked.resolve(owner, name, desc);
		if (field != null) fields.add(new Site(field, isWrite, code));
	}

	/** Passes what each caller is behind on to what it calls, until nothing more comes. */
	private void follow() throws IOException {
		for (String method : open) {
			String type = method.substring(0, method.indexOf('#'));
			String key = method.substring(type.length() + 1);
			Set<String> types = hooked.types(type);
			for (Call call : calls.get(key)) {
				// Through a class below, or through a type above, as an interface that the platform gives the class.
				boolean isThis = types.contains(call.owner()) || hooked.types(call.owner()).contains(type);
				if (isThis && !call.from().place().equals(method)) callers.computeIfAbsent(method, one -> new ArrayList<>()).add(call.from());
			}
			ways.put(method, new LinkedHashSet<>(List.of(used(type, key))));
		}
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Map.Entry<String, List<Code>> called : callers.entrySet()) {
				Set<String> behind = gates.computeIfAbsent(called.getKey(), one -> new TreeSet<>());
				Set<Set<String>> there = ways.computeIfAbsent(called.getKey(), one -> new LinkedHashSet<>());
				for (Code caller : called.getValue()) {
					changed |= behind.addAll(behind(caller));
					changed |= there.addAll(ways(caller));
				}
			}
		}
	}

	/** The hooks that are there when only a mod calls an added method: those that its use brings, none where the game may call it. */
	private Set<String> used(String type, String key) throws IOException {
		Set<String> names = new TreeSet<>();
		for (String above : hooked.types(type)) {
			if (!above.equals(type) && hooked.isGames(above, key)) return Set.of();
			if (!hooked.declares(above, key)) continue;
			String name = above + "." + key.substring(0, key.indexOf('('));
			names.add(name);
			names.add(name + key.substring(key.indexOf('(')));
		}
		return states.used(all, names);
	}

	/** An added method that mods may call is there for its writes whether anything of ours calls it or not. */
	private Set<String> behind(Code code) {
		return hidden.contains(code.place()) ? gates.getOrDefault(code.place(), Set.of()) : Set.of(code.gate());
	}

	/** What has to be there for a read in a method: the hooks of any one of these, none where it never runs. */
	private Set<Set<String>> ways(Code code) {
		if (hidden.contains(code.place()) || open.contains(code.place())) return ways.getOrDefault(code.place(), Set.of());
		return Set.of(code.gate().equals(ALWAYS) ? Set.of() : Set.of(code.gate()));
	}

	/** @param there the hooks that can be on while none writes the field */
	private boolean isThere(Set<String> way, Set<String> there, Set<String> written) {
		return way.stream().allMatch(gate -> !written.contains(gate) && (gate.startsWith(MIXIN)
				? states.of(gate.substring(MIXIN.length()), all).stream().anyMatch(there::containsAll) : there.contains(gate)));
	}

	private List<Read> judge(Set<String> certain) {
		Map<String, List<Site>> sites = new LinkedHashMap<>();
		fields.forEach(site -> sites.computeIfAbsent(site.field(), one -> new ArrayList<>()).add(site));
		List<Read> found = new ArrayList<>();
		for (String field : hooked.fields()) {
			Set<String> written = new TreeSet<>();
			Set<String> writers = new TreeSet<>();
			Set<String> dead = new TreeSet<>();
			List<Code> reads = new ArrayList<>();
			for (Site site : sites.getOrDefault(field, List.of())) {
				Set<String> behind = behind(site.code());
				if (site.isWrite()) {
					written.addAll(behind);
					(behind.isEmpty() ? dead : writers).add(site.code().place());
				} else {
					reads.add(site.code());
				}
			}
			if (reads.isEmpty() || written.contains(ALWAYS) || writers.isEmpty() && isUnfilled(field, dead)) continue;
			Set<String> off = written.stream().filter(gate -> !gate.startsWith(MIXIN)).collect(Collectors.toCollection(TreeSet::new));
			Set<String> there = states.without(all, off);
			// A hook that is always there may rely on one of those that write it.
			if (!there.containsAll(certain)) continue;
			Map<String, Set<String>> readers = new LinkedHashMap<>();
			Set<String> reading = new TreeSet<>();
			for (Code code : reads) {
				for (Set<String> way : ways(code)) {
					reading.add(code.place());
					if (isThere(way, there, written)) readers.computeIfAbsent(String.join(" and ", new TreeSet<>(way)), one -> new TreeSet<>()).add(code.place());
				}
			}
			// The plainest of the states: with the fewest hooks first.
			String with = readers.keySet().stream().sorted(Comparator.<String>comparingInt(String::length).thenComparing(Comparator.naturalOrder()))
					.findFirst().orElse(null);
			if (with != null) found.add(read(field, with, readers.get(with).iterator().next(), reading.size(), writers, dead, off));
		}
		return found;
	}

	/** Whether the check of the game's constructors has the field: one of them leaves it unset where the platform's fill it. */
	private boolean isUnfilled(String field, Set<String> dead) {
		String type = field.substring(0, field.indexOf('.'));
		return !hooked.isStatic(field) && !NestedClasses.isNumbered(type) && !dead.isEmpty()
				&& dead.stream().allMatch(writer -> writer.startsWith(type + "#<init>(")) && hooked.keepsConstructor(type, all);
	}

	private static Read read(String field, String with, String place, int reading, Set<String> writers, Set<String> dead, Set<String> off) {
		String subject = field.substring(0, field.indexOf(':'));
		StringBuilder problem = new StringBuilder("reads ").append(subject).append(writers.isEmpty() ? ", which nothing writes" : ", which only "
				+ some(writers) + (writers.size() == 1 ? " writes" : " write"));
		if (!dead.isEmpty()) problem.append(" (").append(some(dead)).append(dead.size() == 1 ? " would, but" : " would, but of them").append(" nothing calls)");
		if (reading > 1) problem.append("; ").append(reading - 1).append(reading == 2 ? " other method reads" : " other methods read").append(" it too");
		List<String> states = new ArrayList<>();
		if (!with.isEmpty()) states.add("with " + (with.startsWith(MIXIN) ? with.substring(MIXIN.length()) : "the hook of " + with));
		if (!off.isEmpty()) states.add("where " + (off.size() == 1 ? "the hook of " : "the hooks of ") + some(off) + (off.size() == 1 ? " is" : " are")
				+ " left out");
		return new Read(place, subject, problem.toString(), states.isEmpty() ? "" : " [" + String.join(", ", states) + "]");
	}

	/** A few of them by name, and how many more there are. */
	private static String some(Set<String> names) {
		String first = names.stream().limit(3).collect(Collectors.joining(" and "));
		return names.size() > 3 ? first + " and " + (names.size() - 3) + " more" : first;
	}
}
