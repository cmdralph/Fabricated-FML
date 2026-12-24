package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * What one mod's mixins make of one class of the game, for comparing two forms of it: what Mixin would find wrong, which
 * instructions its injectors would pick, and which of its methods the mixins replace.
 */
public final class MixinProbe {
	/** For all looks at one mod's mixins; a large mod's, at many forms of many classes, need a small part of it. */
	public static final long WORK = 1_000_000_000L;

	/** What of a method a point stands for. */
	public enum Kind {
		/** Some instructions, of which those of the game have to stay the same. */
		PICKED,
		/** The method as a whole: a mixin replaces it, or which instructions are picked can't be told. */
		WHOLE,
		/** The last return, which is another one only where the game's is gone. */
		END,
		/** All loads or stores of a kind, which an ordinal counts. */
		VARIABLES,
		/** What a parameter takes of the variables by type, ordinal or place, or captures. */
		LOCAL,
		/** What a parameter takes of the variables by name. */
		NAMED
	}

	/**
	 * @param handler the handler with its descriptor, empty for a method the mixin puts into the class itself
	 * @param method  the method of the class, as {@code name(args)ret}
	 * @param index   tells the points of a handler apart; -1 says only that it goes into the method
	 */
	public record Key(String mixin, String handler, String method, int index) {
	}

	/**
	 * A variable as Mixin finds it.
	 *
	 * @param name null where the variable table has none for it and Mixin makes one up
	 */
	public record Variable(int slot, String name, String desc) {
		/** Whether it is the same variable: told by its name, which keeps it where its slot changes, or else by its slot. */
		public boolean is(Variable other) {
			return desc.equals(other.desc) && (name != null && other.name != null ? name.equals(other.name) : slot == other.slot);
		}
	}

	/**
	 * @param positions the places of the instructions among the method's real ones
	 * @param seen      for {@link Kind#LOCAL} and {@link Kind#NAMED}, what is taken at each of them: nothing where Mixin finds
	 *                  nothing or can't tell which
	 * @param guessed   whether that is nothing at one of them where an entry Mixin makes up is asked, whose type may be
	 *                  another than the one told here
	 * @param missing   whether that is nothing at one of them although no variable there may be of another type than the one
	 *                  told here: Mixin finds nothing there either
	 */
	public record Point(Kind kind, List<Integer> positions, List<List<Variable>> seen, boolean guessed, boolean missing) {
	}

	/**
	 * @param idle     which handlers find nothing to inject at in a method they go into, by their points of index -1
	 * @param complete false where there was too much to look through
	 */
	public record Look(Set<MixinProblem> problems, Map<Key, Point> points, Set<Key> idle, boolean complete) {
		/** Whether the handler, or the mixin itself, changes the method of the point. */
		public boolean changes(Key point) {
			return !idle.contains(new Key(point.mixin(), point.handler(), point.method(), -1));
		}
	}

	private record Config(String name, MixinChecker.Loaded loaded) {
	}

	private final MixinChecker checker;
	private final List<Config> configs = new ArrayList<>();
	private final Set<String> targets = new TreeSet<>();
	private final Budget work;
	private final int level;
	private Initialisers initialisers;

	/**
	 * @param game  the game's classes
	 * @param files a file of the mod by its path, or null
	 * @param limit what all looks may take together, as {@link #WORK}
	 */
	public MixinProbe(ClassBytesSource game, List<String> names, Function<String, byte[]> files, boolean client, long limit) {
		this(game, names, files, client, limit, MixinLevel.LATEST);
	}

	/** @param level the {@link MixinLevel} by whose rules Mixin runs the mod's mixins */
	public MixinProbe(ClassBytesSource game, List<String> names, Function<String, byte[]> files, boolean client, long limit, int level) {
		this.level = level;
		work = new Budget(limit);
		checker = new MixinChecker(new ClassIndex(game), name -> files.apply(name + ".class"), name -> false, client, level);
		for (String name : names) checker.expect(files.apply(name));
		for (String name : names) {
			MixinChecker.Loaded loaded = checker.load(name, files.apply(name), files);
			if (loaded == null) continue;
			configs.add(new Config(name, loaded));
			loaded.mixins().forEach(mixin -> mixin.targets().stream().filter(target -> !target.startsWith("java/")).forEach(targets::add));
		}
	}

	/** Adds the initialisers that the mod's mixins bring, where it is one of those whose injection points they may move. */
	public void bring(Initialisers all) {
		if (level >= MixinLevel.V0_17_1) return;
		if (isPartial()) all.leaveOut();
		for (Config config : configs) {
			for (MixinClass mixin : config.loaded().mixins()) {
				boolean told = guard(config, mixin, () -> {
					for (MethodNode method : mixin.node().methods) {
						work.spend(1);
						if (method.name.startsWith("<")) mixin.targets().forEach(target -> all.add(target, method));
					}
				});
				if (!told) all.leaveOut();
			}
		}
	}

	/** @param all what {@link #bring} was given for every installed mod; without it nothing is known of the others */
	public void among(Initialisers all) {
		initialisers = all;
	}

	/** Whether some of the mixins weren't read, so that they may go into any class. */
	public boolean isPartial() {
		return checker.isPartial();
	}

	/** The classes the mod's mixins go into, as far as they were read. */
	public Set<String> targets() {
		return targets;
	}

	/**
	 * The methods the mod's mixins write into a class and that Mixin wouldn't put over one that is there already, because their
	 * config asks for {@code @Overwrite}, as {@code name(args)ret}. A mixin that Mixin leaves out writes nothing.
	 */
	public Set<String> writes(String target) {
		return written(target, false).keySet();
	}

	/**
	 * Those of {@link #writes} whose config has a plugin, which may skip the mixin: the mixin, by method. It isn't run here, so
	 * whether it does can't be told.
	 */
	public Map<String, String> skippable(String target) {
		return written(target, true);
	}

	private Map<String, String> written(String target, boolean skippable) {
		Map<String, String> written = new TreeMap<>();
		for (Config config : configs) {
			MixinConfig settings = config.loaded().config();
			if (!settings.overwritesNeedAnnotations() || skippable && !settings.plugin()) continue;
			for (MixinClass mixin : config.loaded().mixins()) {
				if (!mixin.targets().contains(target)) continue;
				List<String> methods = new ArrayList<>();
				boolean told = guard(config, mixin, () -> {
					List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
					for (MethodNode method : mixin.node().methods) {
						work.spend(1L + soft.size());
						if (Additions.isWritten(method)) methods.add(Additions.entry(mixin, soft, method, target, work));
					}
				});
				if (told && !methods.isEmpty() && isTaken(config, mixin)) methods.forEach(method -> written.putIfAbsent(method, mixin.name()));
			}
		}
		return written;
	}

	/**
	 * Runs a look through one mixin.
	 *
	 * @return false where there is too much to look through or it can't be read, so that nothing can be told of it
	 */
	private static boolean guard(Config config, MixinClass mixin, Runnable look) {
		return MixinChecker.guard(new Findings(config.name(), false, false), mixin.name(), "", look);
	}

	/**
	 * Whether Mixin doesn't leave a mixin out before it applies any of it, as it does for a superclass its target doesn't
	 * have. Where there is too much to tell, it is taken.
	 */
	private boolean isTaken(Config config, MixinClass mixin) {
		Findings ignored = new Findings(config.name(), false, false);
		checker.newLook(work);
		CheckContext context = checker.context(ignored, work);
		boolean[] taken = new boolean[1];
		boolean told = MixinChecker.guard(ignored, mixin.name(), "", () -> taken[0] = checker.collectAdditions(context, mixin));
		return taken[0] || !told;
	}

	/** The methods the mod's mixins add to a class for its own use, so not public, as {@code name(args)ret}. */
	public Set<String> keeps(String target) {
		Set<String> keeps = new TreeSet<>();
		for (Config config : configs) {
			for (MixinClass mixin : config.loaded().mixins()) {
				if (!mixin.targets().contains(target)) continue;
				guard(config, mixin, () -> {
					List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
					for (MethodNode method : mixin.node().methods) {
						work.spend(1L + soft.size());
						boolean isOpen = (method.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) != 0;
						if (!isOpen && Additions.isAdded(method)) keeps.add(Additions.entry(mixin, soft, method, target, work));
					}
				});
			}
		}
		return keeps;
	}

	/**
	 * Which of some methods, that nothing of the game's calls any more, the mod's mixins call or hand on themselves, or open
	 * with an {@code @Invoker}: those run all the same ({@link MixinCalls}). Where there is too much to tell, none.
	 *
	 * @param dead  as {@code class#name(args)ret}
	 * @param looks what the mixins make of the classes of those methods, by class
	 * @return as {@code class#name(args)ret}
	 */
	public Set<String> calls(Set<String> dead, Map<String, Look> looks) {
		Set<String> running = new TreeSet<>();
		boolean told = MixinChecker.guard(new Findings("", false, false), "", "", () -> {
			MixinCalls calls = new MixinCalls(dead, looks, work);
			for (Config config : configs) config.loaded().mixins().forEach(calls::add);
			running.addAll(calls.running());
		});
		return told ? running : Set.of();
	}

	/** @param world the game, with the class in the form to look at */
	public Look look(String target, ClassIndex world) {
		Set<MixinProblem> problems = new LinkedHashSet<>();
		Map<Key, Point> points = new LinkedHashMap<>();
		Set<Key> idle = new HashSet<>();
		PointNotes notes = new PointNotes(points, idle, work, world, target, level);
		checker.newLook(work);
		boolean complete = true;
		for (Config config : configs) {
			List<MixinClass> into = config.loaded().mixins().stream().filter(mixin -> mixin.targets().contains(target)).toList();
			if (into.isEmpty()) continue;
			MixinConfig settings = config.loaded().config();
			Findings findings = new Findings(config.name(), settings.isRequired(), settings.plugin());
			CheckContext context = checker.context(world, findings, work);
			context.note(notes);
			context.among(initialisers);
			List<MixinClass> used = new ArrayList<>();
			for (MixinClass mixin : into) {
				complete &= MixinChecker.guard(findings, mixin.name(), "", () -> {
					if (checker.collectAdditions(context, mixin)) used.add(mixin);
				});
			}
			InjectorGroups groups = new InjectorGroups();
			for (MixinClass mixin : used) {
				complete &= MixinChecker.guard(findings, mixin.name(), target, () -> {
					notes.declared(mixin);
					checker.checkTarget(context, settings, groups, mixin, target);
				});
			}
			groups.validate(findings);
			problems.addAll(findings.problems());
		}
		return new Look(problems, points, idle, complete && !work.isSpent() && !checker.isPartial());
	}
}
