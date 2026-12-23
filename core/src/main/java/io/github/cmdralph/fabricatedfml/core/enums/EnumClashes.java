package io.github.cmdralph.fabricatedfml.core.enums;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;

import org.objectweb.asm.Type;

/**
 * Which of the jars that are there together can't all be, for what their mods add to the same enums. One jar may bring
 * tens of thousands of constants and this isn't stopped after a time, so everything is worked out in one pass, at a cost
 * that grows with the number of entries.
 *
 * <p>Where the jars add more code to one enum than its initialiser can hold, those that add the most are left out. A
 * constant's name starts with its mod's id, so of the others that add one name to one enum, the one with the longest id
 * has the best claim to it; but a jar that can't be there without another claimant leaves the name to that one.
 */
public final class EnumClashes {
	/**
	 * The bytes that the constants of all mods may add to the static initialiser of an enum. A method holds 65535; the
	 * largest of the game's extensible enums takes 400 itself, and other mods' mixins may put code there too.
	 */
	static final int MAX_CODE = 60_000;
	/** What is taken for an enum of a mod: nothing patches it, and a computed name may have to be checked. */
	private static final EnumInfo OF_A_MOD = new EnumInfo(Set.of(), Set.of(), Set.of(), -1, 0, null, EnumPatch.NONE);

	private final EnumTable table;
	/** Of each entry that was measured: the same ones are looked at in each step of the settling. */
	private final Map<EnumEntry, Integer> sizes = new IdentityHashMap<>();

	public EnumClashes(EnumTable table) {
		this.table = table;
	}

	/** @param mod the id of the mod whose entry is the reason */
	public record Lost(String mod, String reason) {
	}

	private record Name(String target, String name) {
	}

	/**
	 * Those of the jars that have to be left out, with the reason. Only one of the others goes for a name, and only for a
	 * jar that stays; where each of those that are left loses to another, the last in load order goes.
	 *
	 * @param jars    the entries of each jar in the mods folder, in load order
	 * @param isOfMod whether the jars have the class of an enum that isn't the game's: entries for one that nobody has add
	 *                nothing, so they count for nothing here
	 * @param needs   those of the jars that a jar can't be there without
	 */
	public <K> Map<K, Lost> find(Map<K, List<EnumEntry>> jars, Predicate<String> isOfMod, Function<K, ? extends Iterable<K>> needs) {
		return new Run<>(jars, isOfMod, needs).find();
	}

	private final class Run<K> {
		private final List<K> keys;
		private final Map<K, Integer> places = new HashMap<>();
		private final Function<K, ? extends Iterable<K>> needs;
		/** The constants each jar adds, the first entry of each name. */
		private final List<Map<Name, EnumEntry>> added = new ArrayList<>();
		private final Map<Integer, Lost> lost = new LinkedHashMap<>();
		private final Map<Integer, List<Integer>> direct = new HashMap<>();
		private final Map<Integer, Set<Integer>> reached = new HashMap<>();
		/** Who claims a name that more than one jar adds, the best claim first. */
		private final Map<Name, List<Integer>> claims = new LinkedHashMap<>();
		/** Where in its claims the best one is that isn't lost. */
		private final Map<Name, Integer> best = new HashMap<>();

		private Run(Map<K, List<EnumEntry>> jars, Predicate<String> isOfMod, Function<K, ? extends Iterable<K>> needs) {
			keys = List.copyOf(jars.keySet());
			this.needs = needs;
			for (int jar = 0; jar < keys.size(); jar++) {
				places.put(keys.get(jar), jar);
				Map<Name, EnumEntry> own = new LinkedHashMap<>();
				for (EnumEntry entry : jars.get(keys.get(jar))) {
					if (!table.enums().containsKey(entry.target()) && !isOfMod.test(entry.target())) continue;
					EnumEntry first = own.putIfAbsent(new Name(entry.target(), entry.name()), entry);
					// Two mods of one jar: one that adds a name twice is found when it is checked.
					if (first != null && !first.mod().equals(entry.mod())) lose(jar, entry, EnumChecks.duplicate(first, entry));
				}
				added.add(own);
			}
		}

		private Map<K, Lost> find() {
			leaveOutLargest();
			claimNames();
			giveNames();
			Map<K, Lost> result = new LinkedHashMap<>();
			lost.forEach((jar, why) -> result.put(keys.get(jar), why));
			return result;
		}

		private void lose(int jar, EnumEntry entry, String reason) {
			lost.putIfAbsent(jar, new Lost(entry.mod(), reason));
		}

		/** Leaves out, for each enum that would be overfull, the jars that take the most of it. */
		private void leaveOutLargest() {
			Map<String, Long> total = new TreeMap<>();
			Map<String, List<Integer>> adding = new HashMap<>();
			List<Map<String, Long>> code = new ArrayList<>();
			for (int jar = 0; jar < keys.size(); jar++) {
				Map<String, Long> own = new HashMap<>();
				if (!lost.containsKey(jar)) {
					for (EnumEntry entry : added.get(jar).values()) own.merge(entry.target(), (long) size(entry), Long::sum);
				}
				code.add(own);
				for (Map.Entry<String, Long> one : own.entrySet()) {
					total.merge(one.getKey(), one.getValue(), Long::sum);
					adding.computeIfAbsent(one.getKey(), target -> new ArrayList<>()).add(jar);
				}
			}
			for (String target : List.copyOf(total.keySet())) {
				if (total.get(target) <= MAX_CODE) continue;
				List<Integer> largest = new ArrayList<>(adding.get(target));
				largest.sort(Comparator.<Integer>comparingLong(jar -> code.get(jar).get(target)).thenComparingInt(jar -> jar).reversed());
				for (int jar : largest) {
					if (total.get(target) <= MAX_CODE) break;
					if (lost.containsKey(jar)) continue;
					EnumEntry entry = added.get(jar).values().stream().filter(one -> one.target().equals(target)).findFirst().orElseThrow();
					lose(jar, entry, "its constants take the most room in " + Type.getObjectType(target).getClassName()
							+ ", to which the mods add more than an enum can take");
					code.get(jar).forEach((other, bytes) -> total.merge(other, -bytes, Long::sum));
				}
			}
		}

		private int size(EnumEntry entry) {
			return sizes.computeIfAbsent(entry, one -> EnumExtender.size(one, table.enums().getOrDefault(one.target(), OF_A_MOD)));
		}

		/** What goes for its size takes no name from another. */
		private void claimNames() {
			for (int jar = 0; jar < keys.size(); jar++) {
				if (lost.containsKey(jar)) continue;
				for (Name name : added.get(jar).keySet()) claims.computeIfAbsent(name, key -> new ArrayList<>()).add(jar);
			}
			claims.values().removeIf(claimants -> claimants.size() < 2);
			claims.forEach((name, claimants) -> {
				Set<Integer> all = new HashSet<>(claimants);
				Set<Integer> yielding = new HashSet<>();
				for (int jar : claimants) {
					if (isYielding(jar, all)) yielding.add(jar);
				}
				claimants.sort(Comparator.<Integer, Boolean>comparing(yielding::contains)
						.thenComparingInt(jar -> -added.get(jar).get(name).mod().length()));
			});
		}

		/** Whether the jar can't be there without one of the others, so that taking the name would cost both of them. */
		private boolean isYielding(int jar, Set<Integer> claimants) {
			Set<Integer> needed = reach(jar);
			Set<Integer> fewer = needed.size() < claimants.size() ? needed : claimants;
			Set<Integer> more = fewer == needed ? claimants : needed;
			return fewer.stream().anyMatch(other -> other != jar && more.contains(other) && !reach(other).contains(jar));
		}

		/** Those the jar needs, directly or through others. */
		private Set<Integer> reach(int from) {
			Set<Integer> known = reached.get(from);
			if (known != null) return known;
			Set<Integer> all = new HashSet<>();
			Deque<Integer> open = new ArrayDeque<>(List.of(from));
			while (!open.isEmpty()) {
				for (int needed : direct(open.remove())) {
					if (all.add(needed)) open.add(needed);
				}
			}
			reached.put(from, all);
			return all;
		}

		private List<Integer> direct(int jar) {
			return direct.computeIfAbsent(jar, one -> {
				Set<Integer> needed = new HashSet<>();
				needs.apply(keys.get(one)).forEach(other -> needed.add(places.get(other)));
				return List.copyOf(needed);
			});
		}

		/**
		 * A jar stays once it has the best claim left to each of its names, and the others that claim one go. That may give
		 * further jars the best claim to all of theirs.
		 */
		private void giveNames() {
			Map<Integer, List<Name>> names = new TreeMap<>();
			Map<Integer, Integer> beaten = new HashMap<>();
			claims.forEach((name, claimants) -> {
				for (int i = 0; i < claimants.size(); i++) {
					names.computeIfAbsent(claimants.get(i), jar -> new ArrayList<>()).add(name);
					beaten.merge(claimants.get(i), i == 0 ? 0 : 1, Integer::sum);
				}
			});
			Deque<Integer> free = new ArrayDeque<>();
			names.keySet().stream().filter(jar -> beaten.get(jar) == 0).forEach(free::add);
			Set<Integer> kept = new HashSet<>();
			List<Integer> inOrder = List.copyOf(names.keySet());
			int last = inOrder.size() - 1;
			while (true) {
				Integer next = free.poll();
				if (next == null) {
					while (last >= 0 && (kept.contains(inOrder.get(last)) || lost.containsKey(inOrder.get(last)))) last--;
					if (last < 0) return;
					int jar = inOrder.get(last);
					Name name = names.get(jar).stream().filter(one -> claims.get(one).get(best.getOrDefault(one, 0)) != jar).findFirst().orElseThrow();
					drop(jar, name, claims.get(name).get(best.getOrDefault(name, 0)), names, beaten, free);
				} else if (!lost.containsKey(next) && kept.add(next)) {
					for (Name name : names.get(next)) {
						for (int other : claims.get(name)) {
							if (other != next && !lost.containsKey(other)) drop(other, name, next, names, beaten, free);
						}
					}
				}
			}
		}

		private void drop(int jar, Name name, int winner, Map<Integer, List<Name>> names, Map<Integer, Integer> beaten, Deque<Integer> free) {
			EnumEntry entry = added.get(jar).get(name);
			EnumEntry kept = added.get(winner).get(name);
			boolean isNeeded = reach(jar).contains(winner) && !reach(winner).contains(jar);
			lose(jar, entry, EnumChecks.duplicate(entry, kept) + "; " + kept.mod() + " keeps it, "
					+ (isNeeded ? "as " + entry.mod() + " can't be there without it" : "as its id fits the name best"));
			for (Name claimed : names.get(jar)) {
				List<Integer> claimants = claims.get(claimed);
				int at = best.getOrDefault(claimed, 0);
				if (claimants.get(at) != jar) continue;
				while (at < claimants.size() && lost.containsKey(claimants.get(at))) at++;
				best.put(claimed, at);
				if (at < claimants.size() && beaten.merge(claimants.get(at), -1, Integer::sum) == 0) free.add(claimants.get(at));
			}
		}
	}
}
