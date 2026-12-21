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
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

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

	private final Platform platform;
	private final Seams seams;
	private final ClassIndex world;
	private final boolean client;

	Verifier(Platform platform, Seams seams, ClassIndex world, boolean client) {
		this.platform = platform;
		this.seams = seams;
		this.world = world;
		this.client = client;
	}

	/**
	 * @param configs the mixin configs that will be applied
	 * @param reads   is told each class outside the jar that the result depends on, there or not
	 */
	Verdict verify(SafeArchive jar, List<MixinConfig> configs, Consumer<String> reads) {
		Set<String> broken = new LinkedHashSet<>();
		Set<String> unproven = new LinkedHashSet<>();
		Set<String> triggers = new TreeSet<>();
		Consumer<String> outside = name -> {
			if (!jar.contains(name + ".class")) reads.accept(name);
		};

		ClassBytesSource own = name -> read(jar, name + ".class");
		MixinChecker mixins = new MixinChecker(world.view(Map.of(), outside), own, client);
		Map<String, List<String>> additions = new HashMap<>();
		for (MixinConfig config : configs) {
			String behaviour = config.behaviorVersion() == null ? platform.defaultMixin() : config.behaviorVersion();
			MixinChecker.Result result = mixins.check(config.config(), readQuietly(jar, config.config()), name -> readQuietly(jar, name),
					Versions.compare(behaviour, MixinChecker.TARGETS_MUST_EXIST) >= 0);
			result.additions().forEach((target, added) -> additions.computeIfAbsent(target, key -> new ArrayList<>()).addAll(added));
			for (MixinProblem problem : result.problems()) (problem.broken() ? broken : unproven).add(describe(problem));
		}

		ClassIndex index = world.view(additions, outside);
		LinkChecker links = new LinkChecker(index);
		for (String entry : jar.classEntryNames()) {
			if (entry.startsWith("META-INF/")) continue;
			ClassNode node = own.readNode(entry.substring(0, entry.length() - ".class".length()), ClassReader.SKIP_FRAMES);
			if (node == null || !entry.equals(node.name + ".class")) {
				unproven.add(entry + " can't be read as a class");
				continue;
			}
			seams.collect(node, triggers);
			// A mixin's code runs in its target; the mixin check knows what it can reach there.
			if (isMixin(node)) continue;
			List<LinkProblem> problems = links.check(node).stream().filter(this::counts).toList();
			for (LinkProblem problem : problems) unproven.add(problem.describe());
			if (loadedByPlatform(node)) {
				for (LinkProblem problem : SureFailures.of(node, problems, index)) {
					if (counts(problem)) broken.add(problem.describe());
				}
			}
		}
		unproven.removeAll(broken);
		return new Verdict(List.copyOf(broken), List.copyOf(unproven), triggers);
	}

	/** On a dedicated server, code for the client is never run and its classes aren't there. */
	private boolean counts(LinkProblem problem) {
		return client || !platform.isClientOnly(problem.owner());
	}

	private static String describe(MixinProblem problem) {
		String where = problem.mixin().isEmpty() ? problem.config() : problem.config() + ", " + problem.mixin();
		return "mixin " + where + (problem.target().isEmpty() ? "" : " into " + problem.target()) + ": " + problem.message();
	}

	/** Whether the platform loads the class on this side because of an annotation. */
	private boolean loadedByPlatform(ClassNode node) {
		if (node.visibleAnnotations == null) return false;
		for (AnnotationNode annotation : node.visibleAnnotations) {
			if ((platform.modMarkers().contains(annotation.desc) || platform.hookMarkers().contains(annotation.desc)) && onThisSide(annotation)) return true;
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
