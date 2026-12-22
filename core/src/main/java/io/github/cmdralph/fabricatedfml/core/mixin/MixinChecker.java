package io.github.cmdralph.fabricatedfml.core.mixin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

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

	private final ClassIndex world;
	/** Bytes of configs, refmaps and mixin classes read for one jar: any number of configs may name the same ones. */
	private final Budget reading = new Budget(128L << 20);
	/** Characters of the members and interfaces the jar's mixins give their targets, for each target; the cache keeps them. */
	private final Budget adding = new Budget(4L << 20);
	private final Budget checking = new Budget();
	private final ClassBytesSource mod;
	private final Predicate<String> packages;
	private final boolean client;

	/**
	 * @param world  the game as it will be: class tweaks applied, other mods' classes too
	 * @param mod    the jar's own classes
	 * @param packages whether the game, its libraries or the platform have classes in a package, or in one below it
	 * @param client which side's mixins count
	 */
	public MixinChecker(ClassIndex world, ClassBytesSource mod, Predicate<String> packages, boolean client) {
		this.world = world;
		this.mod = mod;
		this.packages = packages;
		this.client = client;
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
			return result(findings, new CheckContext(world, findings, checking, this::targetsOf), Set.of());
		}
		CheckContext context = new CheckContext(world, findings, checking, this::targetsOf);
		if (config.needsNewerMixin()) {
			findings.add(Failure.MIXIN, "", "", "the config needs Mixin " + config.minVersion() + ", newer than " + MixinConfig.MIXIN_VERSION);
			return result(findings, context, Set.of());
		}
		Set<String> targets = new LinkedHashSet<>();
		List<MixinClass> mixins = read(config, resources, findings);
		for (MixinClass mixin : mixins) {
			targets.addAll(mixin.targets());
			guard(findings, mixin.name(), "", () -> collectAdditions(context, mixin));
		}
		InjectorGroups groups = new InjectorGroups();
		for (MixinClass mixin : mixins) {
			for (String target : mixin.targets()) {
				guard(findings, mixin.name(), target, () -> checkTarget(context, config, groups, mixin, target, targetsMustExist));
			}
		}
		groups.validate(findings);
		return result(findings, context, targets);
	}

	/** What the mixins of one config add, as {@link Result#additions}, without checking them; nothing where Mixin refuses the config. */
	public Map<String, List<String>> additions(String configName, byte[] configJson, Function<String, byte[]> resources) {
		if (configJson == null) return Map.of();
		MixinConfig config;
		try {
			reading.spend(configJson.length);
			config = inherit(configName, MixinConfig.parse(configJson), resources, new ArrayList<>());
			if (coversTheGame(config) || isItsOwnParent(configName, config) || config.needsNewerMixin()) return Map.of();
		} catch (JsonException | RuntimeException | StackOverflowError e) {
			return Map.of();
		}
		Findings ignored = new Findings(configName, false, false);
		CheckContext context = new CheckContext(world, ignored, checking, this::targetsOf);
		for (MixinClass mixin : read(config, resources, ignored)) guard(ignored, mixin.name(), "", () -> collectAdditions(context, mixin));
		return context.additions();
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
		return MixinClass.read(name, data, refmap, findings);
	}

	private Refmap refmap(MixinConfig config, Function<String, byte[]> resources, Findings findings) {
		String name = config.refmap() == null ? "mixin.refmap.json" : config.refmap();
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

	/** The targets of one of the jar's mixin classes, listed in this config or another. */
	private List<String> targetsOf(String name) {
		try {
			byte[] data = mod.read(name);
			if (data == null) return List.of();
			reading.spend(data.length);
			MixinClass mixin = MixinClass.read(name, data, Refmap.NONE, new Findings("", false, false));
			return mixin == null ? List.of() : mixin.targets();
		} catch (IOException e) {
			return List.of();
		}
	}

	private void collectAdditions(CheckContext context, MixinClass mixin) {
		for (String name : mixin.targets()) {
			// Loaded before there are any mixins.
			if (name.startsWith("java/")) continue;
			TargetClass target = context.target(name);
			// One that isn't there is listed all the same: with it the mixin may add something.
			context.add(name, mixin.name(), target == null ? List.of() : Additions.of(mixin, name, target.isInterface(), adding, context.budget()));
		}
	}

	private static int members(MixinClass mixin) {
		return mixin.node().fields.size() + mixin.node().methods.size();
	}

	private void checkTarget(CheckContext context, MixinConfig config, InjectorGroups groups, MixinClass mixin, String name, boolean mustExist) {
		context.budget().spend(1L + members(mixin));
		TargetClass target = context.target(name);
		if (target == null) {
			if (!mixin.pseudo()) missingTarget(context.findings(), config, mixin, name, mustExist);
			return;
		}
		HierarchyCheck.check(context, mixin, target);
		checkInterfaces(context, mixin, name);
		MemberChecks.check(context, config, mixin, target);
		for (MethodNode method : mixin.node().methods) {
			AnnotationNode injector = InjectorType.annotation(method);
			if (injector == null) continue;
			new InjectorCheck(context, config, groups, mixin, target).check(method, injector);
		}
	}

	/** The JVM loads no class one of whose interfaces is missing. */
	private void checkInterfaces(CheckContext context, MixinClass mixin, String target) {
		for (String name : mixin.interfaces()) {
			context.budget().spend(1);
			if (context.world().contains(name) || isInJar(name)) continue;
			context.findings().add(Failure.INJECTION, mixin.name(), target, "the mixin gives it the interface " + name + ", which isn't there");
		}
	}

	private boolean isInJar(String name) {
		try {
			return mod.read(name) != null;
		} catch (IOException e) {
			return false;
		}
	}

	private static void missingTarget(Findings findings, MixinConfig config, MixinClass mixin, String target, boolean mustExist) {
		findings.add(mustExist && config.isRequired() ? Failure.MIXIN : Failure.WARNING, mixin.name(), target, "the game has no class " + target);
	}


	/** Runs a part of the check; input too strange or too large for it is a warning, never an exception. */
	private static void guard(Findings findings, String mixin, String target, Runnable part) {
		try {
			part.run();
		} catch (Budget.Exhausted e) {
			findings.add(Failure.WARNING, mixin, target, TOO_MUCH);
		} catch (RuntimeException | StackOverflowError e) {
			findings.add(Failure.WARNING, mixin, target, "not checked, it can't be read: " + e.getClass().getSimpleName());
		}
	}
}
