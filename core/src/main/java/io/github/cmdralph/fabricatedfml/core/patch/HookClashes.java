package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.Initialisers;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProblem;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

/**
 * Says which of the game's methods have to stay the game's for the mixins of Fabric mods: those whose hook would make a
 * mixin fail that fits the game's method, or do something else there, or would take the last call of a method that such a
 * mixin changes. Only classes that such a mixin goes into are looked at, and of those the ones with hooks first with all
 * hooks and, where that differs, hook by hook.
 */
public final class HookClashes {
	/**
	 * A method of the game's that stays as it is, for one mixin of one mod; or one the platform adds that stays out for a
	 * mixin that may not put its own there ({@link MixinProbe#skippable}).
	 *
	 * @param type   the class, by internal name
	 * @param method as {@code name(args)ret}
	 * @param reason what the hook would do to the mixin
	 */
	public record Clash(String type, String method, String mod, String mixin, String reason) {
	}

	/** What a hook would change for a mixin. */
	private record Difference(String mixin, String reason) {
	}

	/** A form of the class, with what the mod's mixins make of it. */
	private record Side(GamePatches.Form form, MixinProbe.Look look) {
		ClassNode node() {
			return form.patcher().node();
		}
	}

	static final Comparator<Clash> ORDER = Comparator.comparing(Clash::type).thenComparing(Clash::method).thenComparing(Clash::mod);

	private final GamePatches patches;
	/** The game with all that isn't a hook. */
	private final ClassBytesSource others;
	private final MixinProbe probe;
	private final String type;
	private final byte[] game;
	private final Map<String, String> prints = new HashMap<>();

	private HookClashes(GamePatches patches, ClassBytesSource others, MixinProbe probe, String type, byte[] game) {
		this.patches = patches;
		this.others = others;
		this.probe = probe;
		this.type = type;
		this.game = game;
	}

	/** As {@link #find(List, ClassBytesSource, ClassBytesSource, GamePatches, boolean)}, where all of it is in one source. */
	public static List<Clash> find(List<Installed> mods, ClassBytesSource game, GamePatches patches, boolean client) throws IOException {
		return find(mods, game, ClassBytesSource.EMPTY, patches, client);
	}

	/**
	 * @param mods the mods with their mixins
	 * @param game the game's classes before any change of ours
	 * @param rest the libraries and the mods, which may have what a mixin takes from outside the game, such as an interface:
	 *             Mixin leaves out a mixin where that isn't there
	 * @return each method once for each mod that keeps it the game's, and once each that stays for relying on one of those
	 *         ({@link HookNeeds}), in a fixed order
	 */
	static List<Clash> find(List<Installed> mods, ClassBytesSource game, ClassBytesSource rest, GamePatches patches, boolean client)
			throws IOException {
		return find(mods, game, rest, patches, client, MixinProbe.WORK);
	}

	private record Probed(Installed mod, MixinProbe probe) {
	}

	/** @param work as {@link MixinProbe} takes it, for each mod */
	static List<Clash> find(List<Installed> mods, ClassBytesSource game, ClassBytesSource rest, GamePatches patches, boolean client, long work)
			throws IOException {
		ClassBytesSource classes = game.memoised();
		ClassBytesSource all = classes.or(rest).memoised();
		ClassBytesSource others = patches.over(classes, (type, method) -> false).or(rest).memoised();
		try {
			// Each mod is looked at for itself, and there may be many.
			List<Probed> probes = mods.parallelStream().filter(mod -> !mod.mixinConfigs().isEmpty()).map(mod -> new Probed(mod,
					new MixinProbe(all, mod.mixinConfigs(), mod.onClassPath(), client, work, mod.mixinLevel()))).toList();
			Initialisers initialisers = new Initialisers();
			for (Probed one : probes) one.probe().bring(initialisers);
			List<Clash> clashes = probes.parallelStream().flatMap(one -> {
				try {
					one.probe().among(initialisers);
					return of(one.mod(), others, patches, one.probe(), classes, client).stream();
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			}).sorted(ORDER).toList();
			return HookNeeds.extend(clashes, patches);
		} catch (UncheckedIOException e) {
			throw new IOException(e.getCause().getMessage(), e.getCause());
		}
	}

	/**
	 * What the platform adds to classes and a mod's mixin writes into them too, by class. Mixin refuses to load such a class for
	 * a config that asks for {@code @Overwrite}, and puts the mod's in the place of the platform's for any other.
	 *
	 * @param rest as {@link #find(List, ClassBytesSource, ClassBytesSource, GamePatches, boolean)} takes it
	 */
	static Map<String, Set<String>> brought(List<Installed> mods, ClassBytesSource game, ClassBytesSource rest, GamePatches patches, boolean client)
			throws IOException {
		ClassBytesSource all = game.or(rest).memoised();
		Map<String, Set<String>> brought = new TreeMap<>();
		for (Installed mod : mods) {
			if (mod.mixinConfigs().isEmpty()) continue;
			MixinProbe probe = new MixinProbe(all, mod.mixinConfigs(), mod.onClassPath(), client, MixinProbe.WORK);
			for (String type : probe.targets()) {
				if (!patches.membered().contains(type)) continue;
				Set<String> both = new TreeSet<>(probe.writes(type));
				both.retainAll(patches.members(type));
				if (!both.isEmpty()) brought.computeIfAbsent(type, key -> new TreeSet<>()).addAll(both);
			}
		}
		return brought;
	}

	private static List<Clash> of(Installed mod, ClassBytesSource others, GamePatches patches, MixinProbe probe, ClassBytesSource classes,
			boolean client) throws IOException {
		List<Clash> clashes = new ArrayList<>(skippable(mod.name(), patches, probe));
		Map<String, List<String>> moved = patches.moved();
		Map<String, List<String>> uncalled = patches.uncalled(client);
		Set<String> targets = probe.targets();
		if (probe.isPartial()) {
			targets = new TreeSet<>(targets);
			targets.addAll(patches.hooked());
			for (String method : moved.keySet()) targets.add(method.substring(0, method.indexOf('#')));
			for (String method : uncalled.keySet()) targets.add(method.substring(0, method.indexOf('#')));
		}
		// What the mod calls itself can only be told with what its mixins make of all the classes that lose a call.
		Map<String, MixinProbe.Look> dropping = new HashMap<>();
		for (String type : targets) {
			byte[] data = isOfAny(type, uncalled) ? classes.read(type) : null;
			if (data != null) dropping.put(type, new HookClashes(patches, others, probe, type, data).side(Set.of()).look());
		}
		Set<String> called = dropping.isEmpty() ? Set.of() : probe.calls(uncalled.keySet(), dropping);
		for (String type : targets) {
			boolean isHooked = patches.hooked().contains(type);
			boolean isLeft = isOfAny(type, moved);
			MixinProbe.Look dropped = dropping.get(type);
			byte[] data = isHooked || isLeft || dropped != null ? classes.read(type) : null;
			if (data == null) continue;
			HookClashes one = new HookClashes(patches, others, probe, type, data);
			if (isHooked) {
				one.blame().forEach((method, difference) ->
						clashes.add(new Clash(type, method, mod.name(), difference.mixin(), difference.reason())));
			}
			if (isLeft) clashes.addAll(one.passedOver(mod.name(), moved));
			if (dropped != null) clashes.addAll(one.dropped(mod.name(), uncalled, dropped, called));
		}
		return clashes.stream().filter(distinctMethod()).toList();
	}

	/**
	 * The added methods left out for a mod's ({@link #brought}) that are missing where its config's plugin skips the mixin.
	 * Mixin stops where it finds the platform's there, so it can't be left in to be safe.
	 */
	private static List<Clash> skippable(String mod, GamePatches patches, MixinProbe probe) {
		List<Clash> clashes = new ArrayList<>();
		patches.brought().forEach((type, left) -> probe.skippable(type).forEach((method, mixin) -> {
			if (left.contains(method)) {
				clashes.add(new Clash(type, method, mod, mixin, "the config's plugin may skip the mixin, and the platform's is left out all the same"));
			}
		}));
		return clashes;
	}

	/** One reason is enough for a hook. */
	private static Predicate<Clash> distinctMethod() {
		Set<String> seen = new HashSet<>();
		return clash -> seen.add(clash.type() + "#" + clash.method());
	}

	/** Whether a method of this class is among those, as {@code class#name(args)ret}. */
	private static boolean isOfAny(String type, Map<String, List<String>> methods) {
		return methods.keySet().stream().anyMatch(method -> method.startsWith(type + "#"));
	}

	/** The hooks that no longer call a method a mixin changes, but another of its name that only the platform has. */
	private List<Clash> passedOver(String mod, Map<String, List<String>> moved) throws IOException {
		return without(mod, moved, side(Set.of()).look(), Set.of(), method -> "it would no longer call " + method + ", which the mixin changes");
	}

	/** The hooks that took the last calls of a method a mixin changes, unless the mod calls it itself. */
	private List<Clash> dropped(String mod, Map<String, List<String>> uncalled, MixinProbe.Look look, Set<String> called) {
		return without(mod, uncalled, look, called, method -> "nothing would call " + method + " any more, which the mixin changes");
	}

	/**
	 * @param methods by a method, as {@code class#name(args)ret}, the hooks that leave it behind
	 * @param look    what the mixins make of the class without its hooks
	 * @param mine    the methods that run whatever the hooks call, as {@code class#name(args)ret}
	 * @param reason  what to say of a method, by its readable name
	 */
	private List<Clash> without(String mod, Map<String, List<String>> methods, MixinProbe.Look look, Set<String> mine, UnaryOperator<String> reason) {
		Map<String, String> mixins = new TreeMap<>();
		look.points().keySet().stream().filter(look::changes).forEach(key -> mixins.putIfAbsent(key.method(), key.mixin()));
		List<Clash> clashes = new ArrayList<>();
		methods.forEach((method, hooks) -> {
			if (!method.startsWith(type + "#")) return;
			String own = method.substring(type.length() + 1);
			String mixin = mixins.getOrDefault(own, mixins.get(""));
			if (mixin == null && look.complete() || mine.contains(method)) return;
			for (String hook : hooks) {
				int split = hook.indexOf('#');
				clashes.add(new Clash(hook.substring(0, split), hook.substring(split + 1), mod, mixin == null ? "" : mixin,
						reason.apply(method.replace('/', '.').replaceFirst("\\(.*", ""))));
			}
		});
		return clashes;
	}

	/** The methods that stay the game's, by class. */
	public static Map<String, Set<String>> kept(Collection<Clash> clashes) {
		Map<String, Set<String>> kept = new TreeMap<>();
		for (Clash clash : clashes) kept.computeIfAbsent(clash.type(), type -> new TreeSet<>()).add(clash.method());
		return kept;
	}

	/** The hooks to leave out, each with the first thing it would change. */
	private Map<String, Difference> blame() throws IOException {
		Map<String, Difference> blamed = new TreeMap<>();
		Set<String> hooks = new TreeSet<>(patches.hooks(type));
		Side base = side(Set.of());
		if (base.form().patched().failure() != null) return blamed;
		Side full = side(hooks);
		Difference any = difference(base, full);
		if (any == null) return blamed;
		if (!base.look().complete() || !full.look().complete()) {
			for (String hook : hooks) blamed.put(hook, any);
			return blamed;
		}
		for (String hook : hooks) {
			Difference difference = difference(base, side(Set.of(hook)));
			if (difference != null) blamed.put(hook, difference);
		}
		Set<String> rest = new LinkedHashSet<>(hooks);
		rest.removeAll(blamed.keySet());
		blameTogether(base, rest, blamed);
		return blamed;
	}

	/** What only several hooks together change: the fewest that still do, until the rest changes nothing. */
	private void blameTogether(Side base, Set<String> rest, Map<String, Difference> blamed) throws IOException {
		while (!rest.isEmpty()) {
			Difference difference = difference(base, side(rest));
			if (difference == null) return;
			Set<String> few = new LinkedHashSet<>(rest);
			for (String hook : rest) {
				few.remove(hook);
				if (difference(base, side(few)) == null) few.add(hook);
			}
			// Where the work for a mod runs out on the way, none of the rest is known to be safe.
			if (few.isEmpty()) few.addAll(rest);
			for (String hook : few) blamed.put(hook, difference);
			rest.removeAll(few);
		}
	}

	private Side side(Set<String> hooks) throws IOException {
		GamePatches.Form form = patches.form(type, game, hooks::contains, prints);
		byte[] bytes = form.patched().bytes();
		ClassIndex world = new ClassIndex(name -> name.equals(type) ? bytes : others.read(name));
		return new Side(form, probe.look(type, world));
	}

	/** For a handler whose methods can't be told: that one of these hooks changes its method. */
	private static String anyChanged(Side base, Side other, Collection<String> hooks) {
		for (String hook : hooks) {
			List<String> before = base.form().patcher().origins(hook);
			if (before != null && !before.equals(other.form().patcher().origins(hook))) {
				return "which instructions of " + hook + " it picks can't be told";
			}
		}
		return null;
	}

	private Difference difference(Side base, Side other) throws IOException {
		Collection<String> hooks = patches.hooks(type);
		if (!base.look().complete() || !other.look().complete()) return new Difference("", "there is too much in its mixins to look through");
		for (MixinProblem problem : other.look().problems()) {
			if (!base.look().problems().contains(problem)) return new Difference(problem.mixin(), problem.message());
		}
		Set<MixinProbe.Key> keys = new LinkedHashSet<>(base.look().points().keySet());
		keys.addAll(other.look().points().keySet());
		Set<String> ran = null;
		Set<String> run = null;
		for (MixinProbe.Key key : keys) {
			if (key.method().isEmpty()) {
				String change = anyChanged(base, other, hooks);
				if (change != null) return new Difference(key.mixin(), change);
				continue;
			}
			List<String> before = base.form().patcher().origins(key.method());
			// A method only the platform has: nothing of the game's is there to be picked.
			if (before == null && !key.handler().isEmpty()) continue;
			List<String> after = other.form().patcher().origins(key.method());
			MixinProbe.Point was = base.look().points().get(key);
			MixinProbe.Point now = other.look().points().get(key);
			String change = change(key, was == null ? now : was, was, now, before, after, base, other);
			if (change == null && key.index() == -1 && isSynthetic(base, key.method())) {
				if (ran == null) ran = run(base.node());
				if (run == null) run = run(other.node());
				change = moved(key.method(), before, after, ran, run);
			}
			if (change != null) return new Difference(key.mixin(), change);
		}
		return null;
	}

	private static String change(MixinProbe.Key key, MixinProbe.Point point, MixinProbe.Point was, MixinProbe.Point now, List<String> before,
			List<String> after, Side base, Side other) {
		if (point.kind() == MixinProbe.Kind.WHOLE) {
			if (Objects.equals(before, after)) return null;
			if (!key.handler().isEmpty()) return untold(key);
			return before == null ? "it adds " + key.method() + " itself" : "it replaces " + key.method();
		}
		if (was == null || now == null) return "it would go into other methods";
		boolean same = switch (point.kind()) {
			case PICKED -> isSame(base.form().patcher().method(key.method()), before, was.positions(), other.form().patcher().method(key.method()), after,
					now.positions());
			case END -> at(after, now.positions()).equals(at(before, was.positions())) || Collections.disjoint(after, at(before, was.positions()));
			case VARIABLES -> at(before, was.positions()).equals(at(after, now.positions()));
			case LOCAL, NAMED -> findsTheSame(before, was, after, now);
			case WHOLE -> true;
		};
		if (same) return isUnfound(was) && !Objects.equals(before, after) ? untold(key) : null;
		return switch (point.kind()) {
			case LOCAL -> "another variable of the type it looks for would be in " + key.method();
			case NAMED -> "a variable it takes by its name wouldn't be there in " + key.method();
			default -> "it would pick other instructions of " + key.method();
		};
	}

	private static String untold(MixinProbe.Key key) {
		return "what it takes of " + key.method() + " can't be told";
	}

	/**
	 * Whether what a parameter finds in the game's own code can't be told: nothing anywhere, though the mod works there, or
	 * nothing somewhere by what may not be Mixin's types. Nothing then says that it finds it in other code. A place where it
	 * just isn't, among places where it is, Mixin passes over.
	 */
	private static boolean isUnfound(MixinProbe.Point was) {
		return was != null && (was.guessed() || !was.seen().isEmpty() && was.seen().stream().allMatch(List::isEmpty));
	}

	/**
	 * Whether a parameter takes the same variables: at each of the game's instructions as before, and at one the platform
	 * brings as at one of the game's.
	 */
	private static boolean findsTheSame(List<String> before, MixinProbe.Point was, List<String> after, MixinProbe.Point now) {
		Map<String, List<MixinProbe.Variable>> games = new HashMap<>();
		List<String> picked = at(before, was.positions());
		for (int i = 0; i < picked.size(); i++) {
			if (picked.get(i) != null) games.put(picked.get(i), was.seen().get(i));
		}
		picked = at(after, now.positions());
		Set<List<MixinProbe.Variable>> any = new HashSet<>(games.values());
		for (int i = 0; i < picked.size(); i++) {
			List<MixinProbe.Variable> found = now.seen().get(i);
			List<MixinProbe.Variable> game = picked.get(i) == null ? null : games.get(picked.get(i));
			if (game != null ? !isSame(game, found) : !games.isEmpty() && any.stream().noneMatch(one -> isSame(one, found))) return false;
		}
		return true;
	}

	private static boolean isSame(List<MixinProbe.Variable> one, List<MixinProbe.Variable> other) {
		if (one.size() != other.size()) return false;
		for (int i = 0; i < one.size(); i++) {
			if (!one.get(i).is(other.get(i))) return false;
		}
		return true;
	}

	private static List<String> at(List<String> origins, List<Integer> positions) {
		List<String> picked = new ArrayList<>();
		for (int position : positions) picked.add(position >= 0 && position < origins.size() ? origins.get(position) : null);
		return picked;
	}

	/**
	 * Whether the game's instructions are still picked. Where the platform rewrote the code around one, the game's is gone and
	 * one just like it is picked in its place, of as many as there were; one that is still there but no longer picked is
	 * something else.
	 */
	private static boolean isSame(MethodNode method, List<String> before, List<Integer> was, MethodNode hooked, List<String> after, List<Integer> now) {
		Set<String> gone = games(before, was);
		Set<String> still = games(after, now);
		if (!gone.containsAll(still)) return false;
		gone.removeAll(still);
		if (gone.isEmpty()) return true;
		if (method == null || hooked == null || gone.stream().anyMatch(after::contains)) return false;
		List<String> games = Recipe.code(method).stream().map(HookClashes::text).toList();
		List<String> platforms = Recipe.code(hooked).stream().map(HookClashes::text).toList();
		List<String> lost = new ArrayList<>();
		List<String> brought = new ArrayList<>();
		for (int position : new TreeSet<>(was)) {
			if (position >= 0 && position < before.size() && gone.contains(before.get(position))) lost.add(games.get(position));
		}
		for (int position : new TreeSet<>(now)) {
			if (position >= 0 && position < after.size() && after.get(position) == null) brought.add(platforms.get(position));
		}
		return brought.equals(lost)
				&& lost.stream().allMatch(text -> Collections.frequency(games, text) == Collections.frequency(platforms, text));
	}

	/** What an instruction does, whatever variables and labels it names. */
	private static String text(AbstractInsnNode insn) {
		String operands = "";
		if (insn instanceof MethodInsnNode call) operands = call.owner + "." + call.name + call.desc;
		else if (insn instanceof FieldInsnNode field) operands = field.owner + "." + field.name + ":" + field.desc;
		else if (insn instanceof TypeInsnNode type) operands = type.desc;
		else if (insn instanceof LdcInsnNode constant) operands = constant.cst.getClass().getName() + " " + constant.cst;
		else if (insn instanceof IntInsnNode number) operands = String.valueOf(number.operand);
		else if (insn instanceof InvokeDynamicInsnNode dynamic) operands = dynamic.name + dynamic.desc + Arrays.toString(dynamic.bsmArgs);
		return insn.getOpcode() + " " + operands;
	}

	/** The game's instructions among those picked; what the platform brings may be picked besides them. */
	private static Set<String> games(List<String> origins, List<Integer> positions) {
		Set<String> games = new TreeSet<>();
		for (String origin : at(origins, positions)) {
			if (origin != null) games.add(origin);
		}
		return games;
	}

	private static boolean isSynthetic(Side side, String method) {
		MethodNode node = side.form().patcher().method(method);
		return node != null && (node.access & Opcodes.ACC_SYNTHETIC) != 0;
	}

	/** A lambda may stay while the code that ran it runs another, and its name may go to other code. */
	private static String moved(String method, List<String> before, List<String> after, Set<String> ran, Set<String> run) {
		if (ran.contains(method) && !run.contains(method)) return method + " would no longer be run";
		long left = after.stream().filter(origin -> origin != null && origin.startsWith(method + "#")).count();
		return 2 * left < before.size() ? method + " would be other code" : null;
	}

	/** The methods of the class that its other methods call or hand on. */
	private static Set<String> run(ClassNode node) {
		Set<String> run = new HashSet<>();
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call && call.owner.equals(node.name)) run.add(call.name + call.desc);
				if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
				for (Object argument : dynamic.bsmArgs) {
					if (argument instanceof Handle handle && handle.getOwner().equals(node.name)) run.add(handle.getName() + handle.getDesc());
				}
			}
		}
		return run;
	}
}
