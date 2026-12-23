package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** What mods can't be loaded without. */
public final class Needs {
	private Needs() {
	}

	/** The ids of what a jar's mods require on this side. */
	public static Stream<String> of(Candidate candidate, boolean client) {
		return candidate.file().mods().stream().flatMap(mod -> mod.dependencies().stream())
				.filter(dependency -> dependency.type() == Type.REQUIRED && dependency.side().includes(client)).map(dependency -> dependency.id());
	}

	/** Those that need none of the others, or only some that need them in turn. There are always some. */
	public static Set<Candidate> first(Collection<Candidate> candidates, boolean client) {
		List<Candidate> all = List.copyOf(candidates);
		Map<String, Integer> places = new HashMap<>();
		for (int i = 0; i < all.size(); i++) {
			for (String id : Resolver.ids(all.get(i))) places.put(id, i);
		}
		Graph graph = new Graph(all.size());
		for (int i = 0; i < all.size(); i++) {
			for (int needed : among(places, all.get(i), client)) graph.add(i, needed);
		}
		int[] circle = graph.components();
		Set<Integer> later = new HashSet<>();
		for (int i = 0; i < all.size(); i++) {
			for (int needed : among(places, all.get(i), client)) {
				if (circle[needed] != circle[i]) later.add(circle[i]);
			}
		}
		Set<Candidate> first = new LinkedHashSet<>();
		for (int i = 0; i < all.size(); i++) {
			if (!later.contains(circle[i])) first.add(all.get(i));
		}
		return first;
	}

	private static List<Integer> among(Map<String, Integer> places, Candidate candidate, boolean client) {
		return of(candidate, client).map(places::get).filter(Objects::nonNull).toList();
	}
}
