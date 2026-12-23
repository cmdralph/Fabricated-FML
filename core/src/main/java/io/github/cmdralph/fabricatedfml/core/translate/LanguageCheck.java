package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.link.LinkChecker;
import io.github.cmdralph.fabricatedfml.core.link.LinkProblem;
import io.github.cmdralph.fabricatedfml.core.link.SureFailures;

/**
 * Whether the classes of a jar that are mod languages can be loaded and made, as their bytes tell. One that can't would
 * fail while the platform's loader starts, or in its mods.
 */
final class LanguageCheck {
	/** More supertypes than any class has that isn't made to be walked for ever. */
	private static final int MAX_SUPERTYPES = 1024;
	private static final int MAX_REASON = 600;

	private final Platform platform;
	private final boolean client;
	private final ClassIndex index;
	private final LinkChecker links;

	/** @param world what the classes of the jar will run with, the jar itself included */
	LanguageCheck(Platform platform, boolean client, World world) {
		this.platform = platform;
		this.client = client;
		this.index = new ClassIndex(world.game().or(world.base()).or(world.mods()), world.tweaks(), world.additions());
		this.links = new LinkChecker(index);
	}

	/**
	 * @param provider the class that is the language, as Java names it
	 * @return why it can't be used, or null
	 */
	String problem(String provider) {
		String name = provider.replace('.', '/');
		ClassNode node = index.get(name) == null ? null : index.readNode(name, ClassReader.SKIP_FRAMES);
		if (node == null) return provider + " can't be read";
		List<LinkProblem> found = links.check(node).stream().filter(this::counts).toList();
		for (LinkProblem problem : SureFailures.of(node, found, index, true)) {
			if (counts(problem)) return Lines.clean(provider + " can't be loaded: " + problem.describe(), MAX_REASON);
		}
		return implementsService(name) ? null : provider + " is none";
	}

	/** On a dedicated server, code for the client is never run and its classes aren't there. */
	private boolean counts(LinkProblem problem) {
		return client || !platform.isClientOnly(problem.owner());
	}

	private boolean implementsService(String name) {
		String service = platform.languageService().replace('.', '/');
		Deque<String> open = new ArrayDeque<>(List.of(name));
		Set<String> seen = new HashSet<>();
		while (!open.isEmpty() && seen.size() <= MAX_SUPERTYPES) {
			String type = open.remove();
			if (type.equals(service)) return true;
			List<String> above = seen.add(type) ? index.supertypes(type) : null;
			if (above != null) open.addAll(above);
		}
		return false;
	}
}
