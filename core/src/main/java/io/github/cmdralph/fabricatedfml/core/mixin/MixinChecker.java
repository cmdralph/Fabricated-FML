package io.github.cmdralph.fabricatedfml.core.mixin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/**
 * Says before launch which of a mod's mixins would fail against the game as it will be, and what they add to their
 * targets. It works on bytes only: no class of the mod or the game is loaded.
 *
 * <p>A problem is reported as broken only where Mixin is certain to stop on it. Where that can't be told from the bytes
 * (a config plugin, {@code @Dynamic}, members another mixin adds), it is a warning whose message says why.
 */
public final class MixinChecker {
	/** The most mixins of one config that are read; a config listing more is hostile or broken. */
	private static final int MAX_MIXINS = 5_000;
	/** Bytes of one config's mixin classes, which are all parsed at once and then take forty times that. */
	private static final long MAX_PARSED = 8L << 20;

	/** The Mixin behaviour level from which on a missing target class is an error. */
	public static final String TARGETS_MUST_EXIST = "0.17.4";

	private static final String TOO_MUCH = "not checked: there is too much in it to check";
	/** Bytes of configs, refmaps and mixin classes read for one jar: any number of configs may name the same ones. */
	private static final long READING = 128L << 20;
	/** Characters of the members and interfaces the jar's mixins give their targets, for each target; the cache keeps them. */
	private static final long ADDING = 4L << 20;

	private final ClassIndex world;
	private Budget reading = new Budget(READING);
	private Budget adding = new Budget(ADDING);
	private final Budget checking = new Budget();
	/** What a look at one form of a class pays with, too; null outside of looks. */
	private Budget looking;
	/** Whether some of the jar's mixins were never looked at. */
	private boolean leftOut;
	private final CheckContext.Listed listed = new CheckContext.Listed(new HashSet<>(), new HashSet<>());
	private final ClassBytesSource mod;
	private final Predicate<String> packages;
	private final boolean client;
	private final int level;

	/**
	 * @param world  the game as it will be: class tweaks applied, other mods' classes too
	 * @param mod    the jar's own classes
	 * @param packages whether the game, its libraries or the platform have classes in a package, or in one below it
	 * @param client which side's mixins count
	 */
	public MixinChecker(ClassIndex world, ClassBytesSource mod, Predicate<String> packages, boolean client) {
		this(world, mod, packages, client, MixinLevel.LATEST);
	}

	/** @param level the {@link MixinLevel} by whose rules Mixin runs the mod's mixins, where they aren't the latest */
	public MixinChecker(ClassIndex world, ClassBytesSource mod, Predicate<String> packages, boolean client, int level) {
		this.world = world;
		this.mod = mod;
		this.packages = packages;
		this.client = client;
		this.level = level;
	}

	/**
	 * @param problems  what would go wrong
	 * @param additions what the mixins add, by target (internal name), as {@link ClassIndex}'s {@code additions} takes
	 *                  them: fields {@code name:desc}, methods {@code name(args)ret}, interfaces by internal name
	 * @param targets   every class the counted mixins name as a target, whether or not the game has it
	 */
	public record Result(List<MixinProblem> problems, Map<String, List<String>> additions, Set<String> targets) {
	}

	/**
	 * Checks one mixin config.
	 *
	 * @param configName the config's resource name, as the mod's metadata lists it
	 * @param configJson the config, or {@code null} where the jar doesn't have it
	 * @param resources  other resources of the jar by name (the refmap, a parent config); {@code null} where absent
	 */
	public Result check(String configName, byte[] configJson, Function<String, byte[]> resources) {
		return check(configName, configJson, resources, false);
	}

	/** Has to be told of all the mod's configs that will be applied, before one is checked; {@code null} for one that isn't there. */
	public void expect(byte[] configJson) {
		if (configJson == null) return;
		try {
			reading.spend(configJson.length);
			MixinConfig config = MixinConfig.parse(configJson);
			if (!config.needsNewerMixin()) listed.add(config, client);
		} catch (JsonException | RuntimeException | StackOverflowError e) {
			// Its own check says so.
		}
	}

	/** The mixins of this side in all configs it was told of, by internal name. */
	public Set<String> expected() {
		return Collections.unmodifiableSet(listed.mixins());
	}

	/**
	 * @param targetsMustExist whether Mixin stops on a required mixin whose target class is missing, rather than logging
	 *                         it: it does from the behaviour level {@link #TARGETS_MUST_EXIST} on
	 */
	public Result check(String configName, byte[] configJson, Function<String, byte[]> resources, boolean targetsMustExist) {
		MixinConfig written;
		try {
			if (configJson == null) return unusable(configName, "the mixin config is not in the jar");
			reading.spend(configJson.length);
			written = MixinConfig.parse(configJson);
		} catch (Budget.Exhausted e) {
			return new Result(List.of(new MixinProblem(false, configName, "", "", TOO_MUCH)), Map.of(), Set.of());
		} catch (JsonException | RuntimeException | StackOverflowError e) {
			return unusable(configName, "the mixin config can't be read: " + e.getMessage());
		}
		if (coversTheGame(written)) {
			return unusable(configName, "the config claims the package " + written.mixinPackage() + " for mixins, so no class of the game in it could be loaded");
		}
		List<String> parentProblems = new ArrayList<>();
		MixinConfig config = inherit(configName, written, resources, parentProblems);
		Findings findings = new Findings(configName, config.isRequired(), config.plugin());
		for (String problem : parentProblems) findings.add(Failure.WARNING, "", "", problem);
		if (isItsOwnParent(configName, config)) {
			findings.add(Failure.INJECTION, "", "", "the config names itself as its parent");
			return result(findings, new CheckContext(world, findings, checking, this::mixin, listed, level), Set.of());
		}
		CheckContext context = new CheckContext(world, findings, checking, this::mixin, listed, level);
		if (config.needsNewerMixin()) {
			findings.add(Failure.MIXIN, "", "", "the config needs Mixin " + config.minVersion() + ", newer than " + MixinConfig.MIXIN_VERSION);
			return result(findings, context, Set.of());
		}
		listed.add(config, client);
		Set<String> targets = new LinkedHashSet<>();
		List<MixinClass> mixins = new ArrayList<>();
		for (MixinClass mixin : read(config, resources, findings)) {
			targets.addAll(mixin.targets());
			guard(findings, mixin.name(), "", () -> {
				for (String target : mixin.targets()) {
					if (!mixin.pseudo() && context.target(target) == null) missingTarget(findings, config, mixin, target, targetsMustExist);
				}
				if (collectAdditions(context, mixin)) mixins.add(mixin);
			});
		}
		InjectorGroups groups = new InjectorGroups();
		for (MixinClass mixin : mixins) {
			for (String target : mixin.targets()) {
				guard(findings, mixin.name(), target, () -> checkTarget(context, config, groups, mixin, target));
			}
		}
		groups.validate(findings);
		return result(findings, context, targets);
	}

	/** What the mixins of one config add, as {@link Result#additions}, without checking them; nothing where Mixin refuses the config. */
	public Map<String, List<String>> additions(String configName, byte[] configJson, Function<String, byte[]> resources) {
		Loaded loaded = load(configName, configJson, resources);
		if (loaded == null) return Map.of();
		Findings ignored = new Findings(configName, false, false);
		CheckContext context = context(ignored, checking);
		for (MixinClass mixin : loaded.mixins()) guard(ignored, mixin.name(), "", () -> collectAdditions(context, mixin));
		return context.additions();
	}

	/** A config with its parent's settings and the mixins of it that count. */
	record Loaded(MixinConfig config, List<MixinClass> mixins) {
	}

	/** Reads a config without checking it; null where Mixin refuses it. */
	Loaded load(String configName, byte[] configJson, Function<String, byte[]> resources) {
		if (configJson == null) return null;
		MixinConfig config;
		try {
			reading.spend(configJson.length);
			config = inherit(configName, MixinConfig.parse(configJson), resources, new ArrayList<>());
			if (coversTheGame(config) || isItsOwnParent(configName, config) || config.needsNewerMixin()) return null;
			listed.add(config, client);
			return new Loaded(config, read(config, resources, new Findings(configName, false, false)));
		} catch (JsonException | RuntimeException | StackOverflowError e) {
			return null;
		}
	}

	/**
	 * A look at one form of a class has budgets of its own, so that what one took doesn't leave the next one short.
	 *
	 * @param work pays for what the look reads and adds as well, so that all looks together stay bounded
	 */
	void newLook(Budget work) {
		leftOut |= reading.isSpent();
		reading = new Budget(READING);
		adding = new Budget(ADDING);
		looking = work;
	}

	/** Whether something was left out of the look, or of what all looks are at. */
	boolean isPartial() {
		return leftOut || reading.isSpent() || adding.isSpent();
	}

	/** What a check of the loaded mixins shares, against this checker's world. */
	CheckContext context(Findings findings, Budget budget) {
		return context(world, findings, budget);
	}

	CheckContext context(ClassIndex game, Findings findings, Budget budget) {
		return new CheckContext(game, findings, budget, this::mixin, listed, level);
	}

	/** Mixin lets nobody load a class whose name starts with the package of a config. */
	private boolean coversTheGame(MixinConfig config) {
		String name = config.mixinPackage();
		if (name.endsWith(".")) name = name.substring(0, name.length() - 1);
		return !name.isEmpty() && packages.test(name);
	}

	private static boolean isItsOwnParent(String configName, MixinConfig config) {
		return configName.equals(config.parent());
	}

	private static Result unusable(String configName, String message) {
		return new Result(List.of(new MixinProblem(true, configName, "", "", Findings.clip(message))), Map.of(), Set.of());
	}

	private static Result result(Findings findings, CheckContext context, Set<String> targets) {
		return new Result(findings.problems(), context.additions(), targets);
	}

	/** The config with the settings its parent gives it. */
	private static MixinConfig inherit(String configName, MixinConfig config, Function<String, byte[]> resources, List<String> problems) {
		String parent = config.parent();
		if (parent == null || parent.equals(configName)) return config;
		try {
			byte[] data = resources.apply(parent);
			if (data != null) return config.withParent(MixinConfig.parse(data));
			problems.add("the parent config " + parent + " is not in the jar, so its settings are not known");
		} catch (JsonException | RuntimeException | StackOverflowError e) {
			problems.add("the parent config " + parent + " can't be read: " + e.getMessage());
		}
		return config;
	}

	private List<MixinClass> read(MixinConfig config, Function<String, byte[]> resources, Findings findings) {
		List<String> names = config.mixinsFor(client);
		if (names.isEmpty()) return List.of();
		if (config.mixinPackage().isEmpty()) {
			findings.add(Failure.WARNING, "", "", "the config lists mixins but no package, so Mixin loads none of them");
			return List.of();
		}
		if (names.size() > MAX_MIXINS) {
			findings.add(Failure.WARNING, "", "", "the config lists " + names.size() + " mixins; only " + MAX_MIXINS + " are checked");
			names = names.subList(0, MAX_MIXINS);
			leftOut = true;
		}
		Refmap refmap = refmap(config, resources, findings);
		Budget parsed = new Budget(MAX_PARSED);
		List<MixinClass> mixins = new ArrayList<>(names.size());
		Set<String> seen = new LinkedHashSet<>();
		for (String entry : names) {
			String name = config.internalName(entry);
			if (!seen.add(name)) continue;
			guard(findings, name, "", () -> {
				MixinClass mixin = read(name, refmap, parsed, findings);
				if (mixin != null) mixins.add(mixin);
			});
		}
		leftOut |= parsed.isSpent();
		return mixins;
	}

	private MixinClass read(String name, Refmap refmap, Budget parsed, Findings findings) {
		byte[] data;
		try {
			data = mod.read(name);
		} catch (IOException e) {
			data = null;
		}
		if (data == null) {
			findings.add(Failure.MIXIN, name, "", "the mixin class is not in the jar or can't be read from it");
			return null;
		}
		reading.spend(data.length);
		parsed.spend(data.length);
		// One that is too large or too strange to be read, which Mixin may still load, says nothing of its targets.
		byte[] found = data;
		ClassBytesSource bytes = requested -> found;
		leftOut |= bytes.readNode(name, ClassReader.SKIP_CODE) == null;
		return MixinClass.read(name, data, refmap, findings);
	}

	private Refmap refmap(MixinConfig config, Function<String, byte[]> resources, Findings findings) {
		String name = config.refmapName();
		try {
			byte[] data = resources.apply(name);
			if (data != null) {
				reading.spend(data.length);
				return Refmap.parse(data);
			}
			if (config.refmap() != null) findings.add(Failure.WARNING, "", "", "the refmap " + name + " is not in the jar");
		} catch (Budget.Exhausted e) {
			findings.add(Failure.WARNING, "", "", TOO_MUCH);
		} catch (JsonException | RuntimeException | StackOverflowError e) {
			findings.add(Failure.WARNING, "", "", "the refmap " + name + " can't be read: " + e.getMessage());
		}
		return Refmap.NONE;
	}

	private MixinClass mixin(String name) {
		try {
			byte[] data = mod.read(name);
			if (data == null) return null;
			reading.spend(data.length);
			if (looking != null) looking.spend(data.length);
			return MixinClass.read(name, data, Refmap.NONE, new Findings("", false, false));
		} catch (IOException e) {
			return null;
		}
	}

	/** @return whether Mixin uses the mixin at all */
	boolean collectAdditions(CheckContext context, MixinClass mixin) {
		// Those of Java itself are loaded before there are any mixins.
		List<String> targets = mixin.targets().stream().filter(name -> !name.startsWith("java/")).toList();
		boolean fits = true;
		for (String name : targets) {
			context.budget().spend(1);
			TargetClass target = context.target(name);
			if (target != null && !HierarchyCheck.fits(context, mixin, target)) fits = false;
		}
		if (!fits) return false;
		InterfaceChecks.SoftProblem problem = InterfaceChecks.softProblem(context, mixin);
		if (problem != null && problem.isLeftOut()) {
			context.findings().add(Failure.WARNING, mixin.name(), "", "Mixin leaves it out for what it has by @Implements: " + problem.text());
			return false;
		}
		for (String name : targets) {
			TargetClass target = context.target(name);
			if (target != null && problem != null) context.findings().add(Failure.MIXIN, mixin.name(), name, problem.text());
			// One that isn't there is listed all the same: with it the mixin may add something.
			List<String> added = target == null ? List.of() : Additions.of(mixin, name, adding, context.budget());
			if (looking != null) added.forEach(entry -> looking.spend(entry.length()));
			context.add(name, mixin.name(), added);
		}
		return true;
	}

	private static int members(MixinClass mixin) {
		return mixin.node().fields.size() + mixin.node().methods.size();
	}

	void checkTarget(CheckContext context, MixinConfig config, InjectorGroups groups, MixinClass mixin, String name) {
		context.budget().spend(1L + members(mixin));
		TargetClass target = context.target(name);
		if (target == null) return;
		if (name.startsWith("java/")) {
			context.findings().add(Failure.MIXIN, mixin.name(), name, "Mixin can't change a class of Java itself");
			return;
		}
		if (target.info().isPartial()) context.findings().add(Failure.WARNING, mixin.name(), name, "not checked, the class is too large to look into");
		else checkMembers(context, config, groups, mixin, target);
		InterfaceChecks.check(context, mixin, name);
		OverrideCheck.check(context, mixin, target);
	}

	private static void checkMembers(CheckContext context, MixinConfig config, InjectorGroups groups, MixinClass mixin, TargetClass target) {
		MemberChecks.check(context, config, mixin, target);
		for (MethodNode method : mixin.node().methods) {
			AnnotationNode injector = InjectorType.annotation(method);
			if (injector == null) continue;
			new InjectorCheck(context, config, groups, mixin, target).check(method, injector);
		}
	}

	private static void missingTarget(Findings findings, MixinConfig config, MixinClass mixin, String target, boolean mustExist) {
		findings.add(mustExist && config.isRequired() ? Failure.MIXIN : Failure.WARNING, mixin.name(), target, "the game has no class " + target);
	}

	/**
	 * Runs a part of the check; input too strange or too large for it is a warning, never an exception.
	 *
	 * @return whether it ran through
	 */
	static boolean guard(Findings findings, String mixin, String target, Runnable part) {
		try {
			part.run();
			return true;
		} catch (Budget.Exhausted e) {
			findings.add(Failure.WARNING, mixin, target, TOO_MUCH);
		} catch (RuntimeException | StackOverflowError e) {
			findings.add(Failure.WARNING, mixin, target, "not checked, it can't be read: " + e.getClass().getSimpleName());
		}
		return false;
	}
}
