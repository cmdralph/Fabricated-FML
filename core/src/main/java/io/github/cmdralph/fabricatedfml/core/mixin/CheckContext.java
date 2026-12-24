package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** What the parts of one config's check share. */
final class CheckContext {
	private final ClassIndex world;
	private final Findings findings;
	private final Budget budget;
	private final Map<String, TargetClass> targets = new HashMap<>();
	/** By target, then by the mixin that adds them. */
	private final Map<String, Map<String, Set<String>>> added = new LinkedHashMap<>();
	private final Function<String, MixinClass> mixins;
	private final Listed listed;
	private final int level;
	private Initialisers initialisers;

	/** What the injectors pick, where someone asks; null otherwise. */
	private PointNotes notes;

	/** @param listed what all the mod's configs say */
	CheckContext(ClassIndex world, Findings findings, Budget budget, Function<String, MixinClass> mixins, Listed listed, int level) {
		this.world = world;
		this.findings = findings;
		this.budget = budget;
		this.mixins = mixins;
		this.listed = listed;
		this.level = level;
	}

	/**
	 * What configs take for mixins, by internal name.
	 *
	 * @param packages from which nothing else can be loaded, each with a slash at its end
	 * @param mixins   those for this side
	 */
	record Listed(Set<String> packages, Set<String> mixins) {
		void add(MixinConfig config, boolean client) {
			if (config.mixinPackage().isEmpty()) return;
			packages.add(config.internalName(""));
			for (String mixin : config.mixinsFor(client)) mixins.add(config.internalName(mixin));
		}
	}

	boolean isInMixinPackage(String name) {
		return listed.packages().stream().anyMatch(name::startsWith);
	}

	/** Whether one of the mod's configs lists the class for this side. */
	boolean isListed(String name) {
		return listed.mixins().contains(name);
	}

	/** Another of the mod's mixin classes, listed in this config or another; {@code null} where the class is none. */
	MixinClass mixin(String name) {
		return mixins.apply(name);
	}

	/** The targets of another of the mod's mixin classes; empty where the class is none. */
	List<String> mixinTargets(String name) {
		MixinClass mixin = mixin(name);
		return mixin == null ? List.of() : mixin.targets();
	}

	PointNotes notes() {
		return notes;
	}

	void note(PointNotes notes) {
		this.notes = notes;
	}

	ClassIndex world() {
		return world;
	}

	Findings findings() {
		return findings;
	}

	Budget budget() {
		return budget;
	}

	/** @param initialisers those the other mods bring as well, or {@code null} where nothing is known of them */
	void among(Initialisers initialisers) {
		this.initialisers = initialisers;
	}

	/** The mixins' methods with initialisers that go into a method; {@code null} where they aren't all known. */
	List<MethodNode> initialisers(String target, MethodNode method) {
		return initialisers == null ? null : initialisers.into(target, method);
	}

	/** The {@link MixinLevel} by whose rules Mixin runs the mixins. */
	int level() {
		return level;
	}

	/** The target class, or {@code null} where the game doesn't have it. */
	TargetClass target(String name) {
		TargetClass target = targets.get(name);
		if (target != null) return target;
		ClassIndex.ClassInfo info = world.get(name);
		if (info == null) return null;
		target = new TargetClass(name, info, world);
		targets.put(name, target);
		return target;
	}

	void add(String target, String mixin, List<String> entries) {
		added.computeIfAbsent(target, name -> new LinkedHashMap<>()).put(mixin, new LinkedHashSet<>(entries));
	}

	/** What the config's mixins add, by target; with nothing where that isn't there. */
	Map<String, List<String>> additions() {
		Map<String, List<String>> additions = new LinkedHashMap<>();
		added.forEach((target, mixins) -> {
			Set<String> entries = new LinkedHashSet<>();
			mixins.values().forEach(entries::addAll);
			additions.put(target, List.copyOf(entries));
		});
		return additions;
	}

	/** Whether one of the mixins gives the target a method of this name. */
	boolean addsMethod(String target, String name) {
		String prefix = name + "(";
		return added.getOrDefault(target, Map.of()).values().stream().anyMatch(entries -> {
			budget.spend(1L + entries.size());
			return entries.stream().anyMatch(entry -> entry.startsWith(prefix));
		});
	}

	/**
	 * Why a member the target lacks may still be there when Mixin looks, or {@code null} where nothing says so.
	 *
	 * @param mixin the mixin that wants it
	 * @param entry the member as {@code additions} writes it
	 */
	String mayBeAdded(String target, String mixin, String name, String entry) {
		for (Map.Entry<String, Set<String>> other : added.getOrDefault(target, Map.of()).entrySet()) {
			if (!other.getKey().equals(mixin) && other.getValue().contains(entry)) return "another of the mod's mixins adds it";
		}
		return mayBeAdded(name);
	}

	/** By convention a name with {@code $} in it (other than javac's own) is one a mixin adds. */
	static String mayBeAdded(String name) {
		boolean prefixed = name.indexOf('$') >= 0 && !name.startsWith("lambda$") && !name.startsWith("access$")
				&& !name.startsWith("this$") && !name.startsWith("val$");
		return prefixed ? "its name suggests another mixin adds it" : null;
	}
}
