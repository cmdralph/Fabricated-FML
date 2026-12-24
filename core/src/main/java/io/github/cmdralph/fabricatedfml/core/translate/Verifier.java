package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.enums.EnumChecks;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.link.LinkChecker;
import io.github.cmdralph.fabricatedfml.core.link.LinkProblem;
import io.github.cmdralph.fabricatedfml.core.link.SureFailures;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;
import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinChecker;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProblem;
import io.github.cmdralph.fabricatedfml.core.mixin.MovedPoints;
import io.github.cmdralph.fabricatedfml.core.mixin.References;

/** Checks a mod's mixins and links against everything it will run with, and finds the seams it needs. */
final class Verifier {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	/** The most problems of each kind kept for one mod: more would fill memory, the cache and the report for nothing. */
	private static final int MAX_PROBLEMS = 500;
	private static final int MAX_LENGTH = 1000;

	private final Platform platform;
	private final Seams seams;
	private final ClassIndex world;
	private final Predicate<String> packages;
	private final boolean client;
	private final EnumTable enums;

	Verifier(Platform platform, Seams seams, EnumTable enums, ClassIndex world, Predicate<String> packages, boolean client) {
		this.enums = enums;
		this.platform = platform;
		this.seams = seams;
		this.world = world;
		this.packages = packages;
		this.client = client;
	}

	/** A jar that a mod bundles, with those of its mixin configs that are registered. */
	record Bundled(SafeArchive jar, List<MixinConfig> configs) {
	}

	/** What the mixins of the mod and of the libraries it brings add to other classes. */
	Map<String, List<String>> additions(SafeArchive jar, List<Bundled> libraries, List<MixinConfig> configs) {
		Map<String, List<String>> additions = new HashMap<>();
		additions(jar, configs, additions);
		for (Bundled library : libraries) additions(library.jar(), library.configs(), additions);
		return additions;
	}

	private void additions(SafeArchive jar, List<MixinConfig> configs, Map<String, List<String>> additions) {
		MixinChecker mixins = new MixinChecker(world, name -> read(jar, name + ".class"), packages, client);
		for (MixinConfig config : configs) {
			mixins.additions(config.config(), readQuietly(jar, config.config()), name -> readQuietly(jar, name))
					.forEach((target, added) -> additions.computeIfAbsent(target, key -> new ArrayList<>()).addAll(added));
		}
	}

	/**
	 * @param libraries the jars it bundles that are used
	 * @param configs   the mixin configs that will be applied
	 * @param reads     is told each class outside the jar that the result depends on, there or not
	 * @param members   is told about how many bytes the members of each class take: any other mod may name it, and then has
	 *                  them in memory
	 * @param checks    looks at each class of the mod's own
	 * @param points    moves the points of the mod's own mixins; other mods may bring the same libraries, whose stay
	 */
	Verdict verify(SafeArchive jar, ModFile file, List<Bundled> libraries, List<MixinConfig> configs, Consumer<String> reads, LongConsumer members,
			TypeChecks checks, MovedPoints points) {
		Set<String> broken = new LinkedHashSet<>();
		Set<String> unproven = new LinkedHashSet<>();
		Set<String> triggers = new TreeSet<>();
		// First of all, so that generated seams that can't be read don't pass for a damaged class of the mod.
		FileTriggers files = seams.files();
		Consumer<String> outside = name -> {
			String entry = name + ".class";
			if (!jar.contains(entry) && libraries.stream().noneMatch(library -> library.jar().contains(entry))) reads.accept(name);
		};

		ClassIndex index = world.view(Map.of(), outside);
		List<EnumEntry> constants = Discovery.enumEntries(jar, file, problem -> note(broken, problem));
		new EnumChecks(enums, index).check(constants, problem -> note(broken, problem));
		// The hooks that read what the platform added to an enum serve the constants a mod adds to it.
		constants.forEach(constant -> seams.extended(constant.target(), triggers));
		References references = mixins(jar, configs, points, index, triggers, (config, result) -> note(result, "", broken, unproven));
		Map<Bundled, References> theirs = new HashMap<>();
		for (Bundled library : libraries) {
			theirs.put(library, mixins(library.jar(), library.configs(), new MovedPoints(ChangedCalls.EMPTY), index, triggers,
					(config, result) -> note(result, "a library it bundles: ", broken, unproven)));
		}

		LinkChecker links = new LinkChecker(index);
		eachClass(jar, members, unproven, node -> {
			checks.look(node);
			seams.collect(node, references, index, triggers);
			// A mixin's code runs in its target; the mixin check knows what it can reach there.
			if (isMixin(node)) return;
			List<LinkProblem> problems = links.check(node).stream().filter(this::counts).toList();
			for (LinkProblem problem : problems) note(unproven, problem.describe());
			boolean constructed = loadedFor(node, platform.modMarkers());
			if (constructed || loadedFor(node, platform.hookMarkers())) {
				for (LinkProblem problem : SureFailures.of(node, problems, index, constructed)) {
					if (counts(problem)) note(broken, problem.describe());
				}
			}
		});
		for (Bundled library : libraries) {
			eachClass(library.jar(), members, unproven, node -> {
				seams.collect(node, theirs.get(library), index, triggers);
				// Libraries often name others that are optional; only what the game lacks says something about this mod.
				for (LinkProblem problem : links.check(node)) {
					if (counts(problem) && platform.isTweakable(problem.owner())) note(unproven, "a library it bundles: " + problem.describe());
				}
			});
		}
		files.collect(jar, triggers);
		libraries.forEach(library -> files.collect(library.jar(), triggers));
		unproven.removeAll(broken);
		return new Verdict(List.copyOf(broken), List.copyOf(unproven), triggers);
	}

	/**
	 * What checking a library that no mod brings found.
	 *
	 * @param leftOut   the mixin configs that can't be applied, each with why
	 * @param additions what the mixins of its other configs add to classes
	 */
	record Looked(Set<String> triggers, Map<String, List<String>> leftOut, Map<String, List<String>> additions) {
	}

	/**
	 * What a library that no mod brings needs of the platform, and what its mixins do. Its other code isn't linked: nothing
	 * can turn it off, and what it names is often optional.
	 *
	 * @param configs those of its mixin configs that are registered, if they can be applied
	 * @param reads   as for {@link #verify}
	 * @param members as for {@link #verify}
	 */
	Looked look(SafeArchive library, List<MixinConfig> configs, Consumer<String> reads, LongConsumer members) {
		FileTriggers files = seams.files();
		ClassIndex index = world.view(Map.of(), name -> {
			if (!library.contains(name + ".class")) reads.accept(name);
		});
		Set<String> triggers = new TreeSet<>();
		Map<String, List<String>> leftOut = new LinkedHashMap<>();
		Map<String, List<String>> additions = new HashMap<>();
		References references = mixins(library, configs, new MovedPoints(ChangedCalls.EMPTY), index, triggers, (config, result) -> {
			Set<String> broken = new LinkedHashSet<>();
			note(result, "", broken, new LinkedHashSet<>());
			if (!broken.isEmpty()) leftOut.put(config, List.copyOf(broken));
			else result.additions().forEach((target, added) -> additions.computeIfAbsent(target, key -> new ArrayList<>()).addAll(added));
		});
		eachClass(library, members, new LinkedHashSet<>(), node -> seams.collect(node, references, index, triggers));
		files.collect(library, triggers);
		return new Looked(triggers, leftOut, additions);
	}

	/**
	 * Checks each of a jar's configs, and notes what its mixins need.
	 *
	 * @return what the strings in the jar's mixins stand for
	 */
	private References mixins(SafeArchive jar, List<MixinConfig> configs, MovedPoints points, ClassIndex index, Set<String> triggers,
			BiConsumer<String, MixinChecker.Result> found) {
		ClassBytesSource own = name -> read(jar, name + ".class");
		ClassBytesSource moved = name -> points.moved().get(name + ".class");
		MixinChecker mixins = new MixinChecker(index, moved.or(own), packages, client);
		for (MixinConfig config : configs) mixins.expect(readQuietly(jar, config.config()));
		References references = References.of(configs.stream().map(MixinConfig::config).toList(), name -> readQuietly(jar, name));
		points.move(mixins.expected(), own, index, references);
		for (MixinConfig config : configs) {
			String behaviour = config.behaviorVersion() == null ? platform.defaultMixin() : config.behaviorVersion();
			MixinChecker.Result result = mixins.check(config.config(), readQuietly(jar, config.config()), name -> readQuietly(jar, name),
					Versions.compare(behaviour, MixinChecker.TARGETS_MUST_EXIST) >= 0);
			found.accept(config.config(), result);
			// As Mixin resolves them, a refmap included.
			result.targets().forEach(target -> seams.mixedInto(target, triggers));
		}
		return references;
	}

	private static void note(MixinChecker.Result result, String whose, Set<String> broken, Set<String> unproven) {
		for (MixinProblem problem : result.problems()) note(problem.broken() ? broken : unproven, whose + describe(problem));
	}

	/** A class too broken to look at must not stop the launch: the game may never load it. */
	private static void eachClass(SafeArchive jar, LongConsumer members, Set<String> unproven, Consumer<ClassNode> check) {
		for (String entry : jar.classEntryNames()) {
			Fence.check();
			try {
				byte[] data = readQuietly(jar, entry);
				if (data != null) members.accept(ClassIndex.sizeOfMembers(data));
				ClassBytesSource own = name -> data;
				ClassNode node = own.readNode(entry, ClassReader.SKIP_FRAMES);
				if (node == null || !entry.equals(node.name + ".class")) note(unproven, entry + " can't be read as a class");
				else check.accept(node);
			} catch (RuntimeException | StackOverflowError e) {
				note(unproven, entry + " can't be checked: it is damaged, or something it uses is");
			}
		}
	}

	private static void note(Set<String> problems, String problem) {
		problems.add(problems.size() < MAX_PROBLEMS ? Lines.clean(problem, MAX_LENGTH) : Verdict.MORE);
	}

	/** Code for the other side is never run, and its classes aren't there. */
	private boolean counts(LinkProblem problem) {
		return !platform.isAbsent(problem.owner(), client);
	}

	private static String describe(MixinProblem problem) {
		String where = problem.mixin().isEmpty() ? problem.config() : problem.config() + ", " + problem.mixin();
		return "mixin " + where + (problem.target().isEmpty() ? "" : " into " + problem.target()) + ": " + problem.message();
	}

	/** Whether the platform loads the class on this side because of one of these annotations. */
	private boolean loadedFor(ClassNode node, List<String> markers) {
		if (node.visibleAnnotations == null) return false;
		for (AnnotationNode annotation : node.visibleAnnotations) {
			if (markers.contains(annotation.desc) && onThisSide(annotation)) return true;
		}
		return false;
	}

	/** An annotation that lists sides, whatever it calls that value, counts on those only. */
	private boolean onThisSide(AnnotationNode annotation) {
		if (annotation.values == null) return true;
		Set<String> sides = new TreeSet<>();
		for (int i = 1; i < annotation.values.size(); i += 2) {
			Object value = annotation.values.get(i);
			for (Object one : value instanceof List<?> list ? list : List.of(value)) {
				if (one instanceof String[] constant && constant[0].endsWith("/Dist;")) sides.add(constant[1]);
			}
		}
		return sides.isEmpty() || sides.contains(client ? "CLIENT" : "DEDICATED_SERVER");
	}

	private static boolean isMixin(ClassNode node) {
		return Stream.of(node.visibleAnnotations, node.invisibleAnnotations).filter(Objects::nonNull).flatMap(List::stream)
				.anyMatch(annotation -> MIXIN.equals(annotation.desc));
	}

	private static byte[] read(SafeArchive jar, String name) throws IOException {
		return jar.contains(name) ? jar.read(name) : null;
	}

	/**
	 * A mixin config or a refmap, as Mixin gets it from the class loader. Null also for what can't be read: the checks report
	 * it as missing.
	 */
	private static byte[] readQuietly(SafeArchive jar, String name) {
		try {
			return jar.readFromClassPath(name);
		} catch (IOException e) {
			return null;
		}
	}
}
