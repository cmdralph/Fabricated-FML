package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.link.LinkChecker;
import io.github.cmdralph.fabricatedfml.core.link.LinkProblem;
import io.github.cmdralph.fabricatedfml.core.link.SureFailures;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinChecker;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProblem;

/** Checks a mod's mixins and links against everything it will run with, and finds the seams it needs. */
final class Verifier {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	/** The most problems of each kind kept for one mod: more would fill memory, the cache and the report for nothing. */
	private static final int MAX_PROBLEMS = 500;
	private static final int MAX_LENGTH = 1000;
	/**
	 * For all classes of a mod: any other mod may name them, and then has the members of each in memory. Counts the names and
	 * descriptors and {@link #MEMBER} for each; the largest mod has 9 million.
	 */
	private static final long MAX_MEMBERS = 64L << 20;
	private static final int MEMBER = 100;

	private final Platform platform;
	private final Seams seams;
	private final ClassIndex world;
	private final Predicate<String> packages;
	private final boolean client;

	Verifier(Platform platform, Seams seams, ClassIndex world, Predicate<String> packages, boolean client) {
		this.platform = platform;
		this.seams = seams;
		this.world = world;
		this.packages = packages;
		this.client = client;
	}

	/** What the mod's mixins add to other classes. */
	Map<String, List<String>> additions(SafeArchive jar, List<MixinConfig> configs) {
		MixinChecker mixins = new MixinChecker(world, name -> read(jar, name + ".class"), packages, client);
		Map<String, List<String>> additions = new HashMap<>();
		for (MixinConfig config : configs) {
			mixins.additions(config.config(), readQuietly(jar, config.config()), name -> readQuietly(jar, name))
					.forEach((target, added) -> additions.computeIfAbsent(target, key -> new ArrayList<>()).addAll(added));
		}
		return additions;
	}

	/**
	 * @param libraries the jars it bundles that are used
	 * @param configs   the mixin configs that will be applied
	 * @param reads     is told each class outside the jar that the result depends on, there or not
	 */
	Verdict verify(SafeArchive jar, List<SafeArchive> libraries, List<MixinConfig> configs, Consumer<String> reads) {
		Set<String> broken = new LinkedHashSet<>();
		Set<String> unproven = new LinkedHashSet<>();
		Set<String> triggers = new TreeSet<>();
		Consumer<String> outside = name -> {
			String entry = name + ".class";
			if (!jar.contains(entry) && libraries.stream().noneMatch(library -> library.contains(entry))) reads.accept(name);
		};

		ClassIndex index = world.view(Map.of(), outside);
		MixinChecker mixins = new MixinChecker(index, name -> read(jar, name + ".class"), packages, client);
		for (MixinConfig config : configs) {
			String behaviour = config.behaviorVersion() == null ? platform.defaultMixin() : config.behaviorVersion();
			MixinChecker.Result result = mixins.check(config.config(), readQuietly(jar, config.config()), name -> readQuietly(jar, name),
					Versions.compare(behaviour, MixinChecker.TARGETS_MUST_EXIST) >= 0);
			for (MixinProblem problem : result.problems()) note(problem.broken() ? broken : unproven, describe(problem));
		}

		LinkChecker links = new LinkChecker(index);
		AtomicLong members = new AtomicLong();
		eachClass(jar, unproven, node -> {
			members.addAndGet(members(node));
			seams.collect(node, index, triggers);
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
		for (SafeArchive library : libraries) {
			eachClass(library, unproven, node -> {
				members.addAndGet(members(node));
				seams.collect(node, index, triggers);
				// Libraries often name others that are optional; only what the game lacks says something about this mod.
				for (LinkProblem problem : links.check(node)) {
					if (counts(problem) && platform.isTweakable(problem.owner())) note(unproven, "a library it bundles: " + problem.describe());
				}
			});
		}
		if (members.get() > MAX_MEMBERS) note(broken, "its classes have more members than can be kept track of");
		unproven.removeAll(broken);
		return new Verdict(List.copyOf(broken), List.copyOf(unproven), triggers);
	}

	private static long members(ClassNode node) {
		long length = 0;
		for (MethodNode method : node.methods) length += MEMBER + method.name.length() + method.desc.length();
		for (FieldNode field : node.fields) length += MEMBER + field.name.length() + field.desc.length();
		return length;
	}

	/** A class too broken to look at must not stop the launch: the game may never load it. */
	private static void eachClass(SafeArchive jar, Set<String> unproven, Consumer<ClassNode> check) {
		ClassBytesSource classes = name -> read(jar, name + ".class");
		for (String entry : jar.classEntryNames()) {
			try {
				ClassNode node = classes.readNode(entry.substring(0, entry.length() - ".class".length()), ClassReader.SKIP_FRAMES);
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

	/** On a dedicated server, code for the client is never run and its classes aren't there. */
	private boolean counts(LinkProblem problem) {
		return client || !platform.isClientOnly(problem.owner());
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

	/** Null also for what can't be read: the checks report it as missing. */
	private static byte[] readQuietly(SafeArchive jar, String name) {
		try {
			return read(jar, name);
		} catch (IOException e) {
			return null;
		}
	}
}
