package io.github.cmdralph.fabricatedfml.bridge;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Whether anything the mods run with has classes in a package, or in one below it. The classes besides the game's are
 * listed when they are first asked for: most launches have nothing new to check.
 */
final class Packages implements Predicate<String> {
	private final Predicate<String> game;
	private final Supplier<Stream<? extends Collection<String>>> others;
	private Set<String> known;

	/**
	 * @param game   the same for the game alone
	 * @param others the internal names of all other classes
	 */
	Packages(Predicate<String> game, Supplier<Stream<? extends Collection<String>>> others) {
		this.game = game;
		this.others = others;
	}

	@Override
	public synchronized boolean test(String name) {
		if (known == null) {
			known = new HashSet<>();
			others.get().flatMap(Collection::stream).forEach(this::add);
		}
		return known.contains(name) || game.test(name);
	}

	private void add(String className) {
		int end = className.lastIndexOf('/');
		while (end > 0 && known.add(className.substring(0, end).replace('/', '.'))) end = className.lastIndexOf('/', end - 1);
	}
}
