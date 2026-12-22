package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Ordering;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** The order jars load in: what their mods' {@code ordering} asks for, then dependencies first where that is possible. */
final class LoadOrder {
	/** A circle's message names this many of its mods. */
	private static final int NAMED = 5;

	private LoadOrder() {
	}

	/**
	 * The jars with mods that ask to load before one another in a circle, which FML refuses.
	 *
	 * @param others the ids of what else is in FML's list, which a circle can go through
	 */
	static Map<Candidate, String> cycles(Collection<Candidate> jars, Set<String> others, Names names) {
		Map<String, Candidate> owners = new TreeMap<>();
		List<Mod> mods = new ArrayList<>();
		for (Candidate jar : jars) {
			for (Mod mod : jar.file().mods()) {
				owners.put(mod.id(), jar);
				mods.add(mod);
			}
		}
		Set<String> nodes = new TreeSet<>(others);
		nodes.addAll(owners.keySet());
		List<String> ids = List.copyOf(nodes);
		Map<String, Integer> index = new HashMap<>();
		for (int i = 0; i < ids.size(); i++) index.put(ids.get(i), i);
		Graph graph = new Graph(ids.size());
		for (Mod mod : mods) {
			for (Dependency dependency : mod.dependencies()) {
				Integer self = index.get(mod.id());
				Integer target = index.get(dependency.id());
				if (target == null || target.equals(self) || dependency.ordering() == Ordering.NONE) continue;
				if (dependency.ordering() == Ordering.BEFORE) graph.add(self, target);
				else graph.add(target, self);
			}
		}
		int[] component = graph.components();
		Map<Integer, List<String>> circles = new LinkedHashMap<>();
		for (int i = 0; i < ids.size(); i++) circles.computeIfAbsent(component[i], c -> new ArrayList<>()).add(ids.get(i));
		Map<Candidate, String> caught = new LinkedHashMap<>();
		for (List<String> circle : circles.values()) {
			if (circle.size() < 2) continue;
			String listed = circle.stream().limit(NAMED).map(names::label).collect(Collectors.joining(", "));
			if (circle.size() > NAMED) listed += " and " + (circle.size() - NAMED) + " more";
			String reason = "these mods ask to load before one another in a circle: " + listed;
			circle.stream().map(owners::get).filter(Objects::nonNull).forEach(owner -> caught.putIfAbsent(owner, reason));
		}
		return caught;
	}

	/** @param jars without {@link #cycles circles} */
	static List<Candidate> sort(Collection<Candidate> jars, boolean client) {
		List<Candidate> units = jars.stream().sorted((a, b) -> a.file().first().id().compareTo(b.file().first().id())).toList();
		Map<String, Integer> index = new HashMap<>();
		for (int i = 0; i < units.size(); i++) {
			for (Mod mod : units.get(i).file().mods()) index.put(mod.id(), i);
		}
		List<int[]> asked = new ArrayList<>();
		List<int[]> needed = new ArrayList<>();
		for (int i = 0; i < units.size(); i++) {
			for (Mod mod : units.get(i).file().mods()) {
				for (Dependency dependency : mod.dependencies()) {
					Integer target = index.get(dependency.id());
					if (target == null || target == i) continue;
					if (dependency.ordering() == Ordering.BEFORE) {
						asked.add(new int[] { i, target });
					} else if (dependency.ordering() == Ordering.AFTER) {
						asked.add(new int[] { target, i });
					} else if (dependency.side().includes(client)
							&& (dependency.type() == Type.REQUIRED || dependency.type() == Type.OPTIONAL)) {
						needed.add(new int[] { target, i });
					}
				}
			}
		}
		// Mods of several jars can ask for an order no order of the jars has, and two mods can require each other.
		Graph graph = new Graph(units.size());
		graph.addWithoutCircles(asked);
		graph.addWithoutCircles(needed);
		return graph.order().stream().map(units::get).toList();
	}
}
