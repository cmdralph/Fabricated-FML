package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * Sorts the methods the build has recipes for into seams. A feature is loaded with its methods and what they need to
 * work, among it every hook that fills what one of them reads; a method of several features loads with any of them, and
 * brings no other feature along. A seam is the methods that the same triggers load, with what those need, so that the file
 * names each method about once. A method that must always be there is in the seam without triggers and in no other.
 */
final class HookSeams {
	static final String ALWAYS = "always";
	/** What the id starts with of a feature that only a mod's mixin into the platform asks for. */
	private static final String MIXIN = "mixin:";

	/** @param methods the methods by their class */
	record Seam(String id, Set<String> triggers, Map<String, Set<String>> methods) {
		int size() {
			return methods.values().stream().mapToInt(Set::size).sum();
		}
	}

	/**
	 * @param seams  sorted by id
	 * @param silent the methods in which nothing tells what a mod would do about them, with what they use
	 * @param totals counts for the build's log
	 * @param needs  as {@link Needs#groups}
	 * @param own    what each method of our own asks for
	 * @param unread as {@link #unread}
	 */
	record Result(List<Seam> seams, Map<Listing.Method, Set<String>> silent, Map<String, Integer> totals, Map<String, List<List<String>>> needs,
			Map<Listing.Method, Own> own, List<String> unread) {
	}

	/**
	 * @param with     the listed methods that have to be there with it, but for those that always are
	 * @param triggers what in a mod tells that the method is needed
	 * @param always   whether it is needed whatever the mods do
	 */
	record Own(Set<Listing.Method> with, Set<String> triggers, boolean always) {
	}

	private final Game game;
	private final Facts facts;
	private final Walk walk;
	private final Needs needs;
	private final Names names;
	private final HookTriggers hooks;
	private final Listing listing;
	/** Methods that hand-written mixins put into the game: they need as the listed ones do, but are none of the build's. */
	private final Set<Listing.Method> own;
	/** The triggers the platform's own files hit. */
	private final Set<String> files;

	/** The triggers of each method that has any, each with the features it stands for. */
	private final Map<Listing.Method, Map<String, Set<String>>> telling = new TreeMap<>();
	private final Map<Listing.Method, Set<String>> silent = new TreeMap<>();
	/**
	 * More ways to load a method, each with the features it stands for. Unlike {@link #telling}, they say nothing about
	 * whether it has to be there whatever the mods do.
	 */
	private final Map<Listing.Method, Map<String, Set<String>>> more = new TreeMap<>();
	/** The methods that must be there whatever the mods do: those a mod or the platform may call. */
	private final Set<Listing.Method> added = new TreeSet<>();
	/** The hooks that must be there, since what needs them can't be seen. */
	private final Set<Listing.Method> flagged = new TreeSet<>();

	private HookSeams(Game game, Listing listing, Set<String> files, Set<Listing.Method> own) {
		this.game = game;
		this.listing = listing;
		this.files = files;
		this.own = own;
		this.names = new Names(game.vocabulary, game.platformClasses());
		this.facts = new Facts(game, names);
		this.walk = new Walk(game, facts);
		this.needs = new Needs(game, facts, listing.with(own));
		this.hooks = new HookTriggers(game, facts, walk, names);
	}

	/**
	 * @param files the triggers the platform's own files hit
	 * @param own   methods of our own mixins, which are among the platform's classes of the game
	 */
	static Result of(Game game, Listing listing, Set<String> files, Set<Listing.Method> own) throws IOException {
		return new HookSeams(game, listing, files, own).sort();
	}

	private Result sort() throws IOException {
		for (Listing.Method part : listing.methods()) read(part);
		Map<Listing.Method, HookTriggers.Found> told = new TreeMap<>();
		for (Listing.Method part : own) {
			ClassNode owner = game.node(part.owner());
			MethodNode method = method(owner, part);
			needs.add(part, owner, method);
			told.put(part, hooks.of(HookPoints.of(game, walk, part.owner(), method), owner, method));
		}
		readers();
		feeds();
		Set<Listing.Method> owned = owned();
		listing.methods().stream().filter(part -> part.kind() == Listing.Kind.ADDED && !owned.contains(part)).forEach(added::add);
		Map<Listing.Method, Set<Listing.Method>> all = needs.all();
		Map<String, List<List<String>>> groups = needs.groups(owned);
		Map<Listing.Method, Set<Listing.Method>> together = new TreeMap<>(needs.together(all, groups));

		Map<String, Set<String>> triggers = new TreeMap<>();
		Map<String, Set<Listing.Method>> members = new TreeMap<>();
		telling.forEach((part, found) -> found.forEach((trigger, families) -> families.forEach(family -> {
			triggers.computeIfAbsent(family, id -> new TreeSet<>()).add(trigger);
			members.computeIfAbsent(family, id -> new TreeSet<>()).add(part);
		})));

		Set<Listing.Method> lone = attach(all, members);
		more.forEach((part, found) -> found.forEach((trigger, families) -> families.forEach(family -> {
			triggers.computeIfAbsent(family, id -> new TreeSet<>()).add(trigger);
			members.computeIfAbsent(family, id -> new TreeSet<>()).add(part);
		})));
		Set<Listing.Method> always = closure(added, needs.calls());
		Set<Listing.Method> kept = new TreeSet<>(flagged);
		kept.addAll(lone);
		listing.methods().stream().filter(Listing.Method::required).forEach(kept::add);
		// The hooks an added method calls are loaded too, so what they rely on has to be.
		always.stream().filter(part -> part.kind() != Listing.Kind.ADDED).forEach(kept::add);
		always.addAll(closure(kept, together));
		int others = always.size();
		servePlatform(always, together);

		List<Seam> seams = seams(together, always, triggers, members);
		if (!always.isEmpty()) seams.add(new Seam(ALWAYS, Set.of(), byClass(always)));
		seams.sort((a, b) -> a.id().compareTo(b.id()));
		Map<Listing.Method, Own> owns = new TreeMap<>();
		for (Listing.Method part : own) {
			Set<Listing.Method> with = closure(Set.of(part), together);
			with.removeAll(own);
			with.removeAll(always);
			owns.put(part, new Own(with, told.get(part).triggers().keySet(), told.get(part).always()));
		}
		List<String> unread = unread(needs.acting(), seams);
		Map<String, Integer> totals = totals(seams, always, always.size() - others, lone, owned);
		totals.put("unread", unread.size());
		return new Result(seams, silent, totals, groups, owns, unread);
	}

	/**
	 * Each hook that can load without one that reads what it puts into state, as {@code writer without reader}: none, as
	 * long as each seam that lists the one also lists the other, or the other is always there.
	 *
	 * @param readers by hook, those that read what it writes
	 */
	static List<String> unread(Map<Listing.Method, Set<Listing.Method>> readers, List<Seam> seams) {
		List<Seam> loaded = seams.stream().filter(seam -> !seam.id().equals(ALWAYS)).toList();
		Set<Listing.Method> listed = new TreeSet<>(readers.keySet());
		readers.values().forEach(listed::addAll);
		Set<Listing.Method> always = new TreeSet<>();
		seams.stream().filter(seam -> seam.id().equals(ALWAYS))
				.forEach(seam -> listed.stream().filter(part -> lists(seam, part)).forEach(always::add));
		List<String> unread = new ArrayList<>();
		readers.forEach((writer, some) -> some.stream().filter(reader -> !always.contains(reader))
				.filter(reader -> always.contains(writer) || loaded.stream().anyMatch(seam -> lists(seam, writer) && !lists(seam, reader)))
				.forEach(reader -> unread.add(writer.at() + " without " + reader.at())));
		return unread;
	}

	private static boolean lists(Seam seam, Listing.Method part) {
		return seam.methods().getOrDefault(part.owner(), Set.of()).contains(part.method());
	}

	/**
	 * Adds what the platform itself needs, as one more mod: to the methods that are always there what the code they run and
	 * the platform's files ask for, and to what any other goes together with what the code that one runs does.
	 */
	private void servePlatform(Set<Listing.Method> always, Map<Listing.Method, Set<Listing.Method>> together) {
		PlatformsOwn platform = new PlatformsOwn(game);
		Set<String> hit = new TreeSet<>(files);
		do hit.addAll(platform.triggers(always));
		while (always.addAll(closure(told(hit), together)));
		for (Listing.Method part : listing.with(own).methods()) {
			if (always.contains(part)) continue;
			Set<Listing.Method> more = told(new PlatformsOwn(game).triggers(List.of(part)));
			more.removeAll(always);
			if (more.isEmpty()) continue;
			more.addAll(together.getOrDefault(part, Set.of()));
			together.put(part, more);
		}
	}

	/** The methods that any of these triggers tells of. */
	private Set<Listing.Method> told(Set<String> hit) {
		Set<Listing.Method> told = new TreeSet<>();
		for (Map<Listing.Method, Map<String, Set<String>>> ways : List.of(telling, more)) {
			ways.forEach((part, triggers) -> {
				if (triggers.keySet().stream().anyMatch(hit::contains)) told.add(part);
			});
		}
		return told;
	}

	/**
	 * The seams of the features: methods by the triggers of every feature they are of, each with what they need, since a
	 * mixin into a class loads only the seams that list it.
	 */
	private static List<Seam> seams(Map<Listing.Method, Set<Listing.Method>> together, Set<Listing.Method> always,
			Map<String, Set<String>> triggers, Map<String, Set<Listing.Method>> members) {
		Map<Listing.Method, Set<String>> loadedBy = new TreeMap<>();
		Map<Listing.Method, Set<String>> features = new TreeMap<>();
		Map<String, Integer> sizes = new TreeMap<>();
		members.forEach((family, seeds) -> {
			Set<Listing.Method> methods = closure(seeds, together);
			methods.removeAll(always);
			sizes.put(family, methods.size());
			for (Listing.Method method : methods) {
				loadedBy.computeIfAbsent(method, key -> new TreeSet<>()).addAll(triggers.get(family));
				features.computeIfAbsent(method, key -> new TreeSet<>()).add(family);
			}
		});
		Map<String, Set<Listing.Method>> alike = new LinkedHashMap<>();
		Map<String, Set<String>> their = new TreeMap<>();
		loadedBy.forEach((method, hit) -> {
			String key = String.join("\n", hit);
			alike.computeIfAbsent(key, ignored -> new TreeSet<>()).add(method);
			their.put(key, hit);
		});
		List<Seam> seams = new ArrayList<>();
		Map<String, Integer> named = new TreeMap<>();
		alike.forEach((key, group) -> {
			Set<Listing.Method> methods = closure(group, together);
			methods.removeAll(always);
			// Named after the narrowest feature they are all of, or else of one of them; after what a mixin marks only if
			// there is nothing else.
			String family = features.get(group.iterator().next()).stream()
					.min(java.util.Comparator.<String, Boolean>comparing(one -> one.startsWith(MIXIN)).thenComparing(sizes::get)
							.thenComparing(one -> one))
					.orElseThrow();
			int nth = named.merge(family, 1, Integer::sum);
			seams.add(new Seam(nth == 1 ? family : family + "#" + nth, their.get(key), byClass(methods)));
		});
		return seams;
	}

	private void read(Listing.Method part) throws IOException {
		ClassNode owner = game.after.readNode(part.owner());
		MethodNode method = owner == null ? null : method(owner, part);
		if (method == null) throw new IOException("The listing names " + part.at() + ", which the patched game doesn't have");
		needs.add(part, owner, method);
		// What the game never calls by itself has no trigger: it is always there, or goes with what calls it.
		if (part.kind() == Listing.Kind.ADDED) return;
		List<HookPoint> points = HookPoints.of(game, walk, part.owner(), method);
		HookTriggers.Found found = hooks.of(points, owner, method);
		if (found.always()) flagged.add(part);
		found.mixable().forEach(mark -> more(part, mark, MIXIN + names.readable(mark.substring(Seams.MIXED.length()))));
		if (found.triggers().isEmpty()) {
			silent.put(part, points.stream().map(point -> point.hook().toString()).collect(java.util.stream.Collectors.toCollection(TreeSet::new)));
		} else {
			telling.put(part, found.triggers());
		}
	}

	private void more(Listing.Method part, String trigger, String family) {
		more.computeIfAbsent(part, key -> new TreeMap<>()).computeIfAbsent(trigger, key -> new TreeSet<>()).add(family);
	}

	/**
	 * Adds, to the hooks that read state, what fills it from outside them: a call of the platform's, its files, and the
	 * constants a mod adds to an enum of the game's, where the state is what the platform added to that. A mod adds them
	 * with a file, or by calling the enum's {@code create}.
	 */
	private void feeds() {
		Set<Listing.Method> listed = Set.copyOf(listing.methods());
		Map<String, Map<Listing.Method, Set<String>>> read = needs.readByHook();
		Feeds.of(game, facts, names, read).forEach((part, found) -> {
			if (listed.contains(part)) found.forEach((trigger, families) -> families.forEach(family -> more(part, trigger, family)));
		});
		read.forEach((field, readers) -> {
			String owner = field.substring(0, field.indexOf('.'));
			if (!game.isGame(owner) || !game.isBelow(owner, game.vocabulary.extensible())) return;
			String trigger = game.vocabulary.does(Vocabulary.Habit.FACTORIES) ? owner + ".create" : Seams.ENUM + owner;
			readers.keySet().stream().filter(listed::contains).forEach(part -> more(part, trigger, Seams.ENUM + names.readable(owner)));
		});
	}

	private static MethodNode method(ClassNode owner, Listing.Method part) {
		return owner.methods.stream().filter(one -> (one.name + one.desc).equals(part.method())).findFirst().orElse(null);
	}

	/** Adds what a mod reads the state with that a method, or a helper of its own, writes. */
	private void readers() {
		Map<Listing.Method, Set<Trigger>> readers = needs.readers(names);
		for (Listing.Method part : listing.methods()) {
			if (part.kind() == Listing.Kind.ADDED) continue;
			Set<Trigger> ways = new TreeSet<>(readers.getOrDefault(part, Set.of()));
			needs.calls().getOrDefault(part, Set.of()).stream().filter(called -> called.kind() == Listing.Kind.ADDED)
					.forEach(called -> ways.addAll(readers.getOrDefault(called, Set.of())));
			if (ways.isEmpty() || flagged.contains(part)) continue;
			Map<String, Set<String>> found = telling.computeIfAbsent(part, key -> new TreeMap<>());
			ways.forEach(trigger -> hooks.add(trigger, found));
			silent.remove(part);
		}
	}

	/**
	 * The added methods that only listed methods call: private ones that no method of their class or of those nested with it
	 * calls, beside listed ones.
	 */
	private Set<Listing.Method> owned() {
		Set<Listing.Method> owned = new TreeSet<>();
		Set<Listing.Method> called = new TreeSet<>();
		needs.calls().values().forEach(called::addAll);
		Set<String> listed = listing.methods().stream().map(Listing.Method::at).collect(java.util.stream.Collectors.toSet());
		for (Listing.Method part : called) {
			MethodNode method = game.method(part.owner(), part.method().substring(0, part.method().indexOf('(')),
					part.method().substring(part.method().indexOf('(')));
			if (part.kind() == Listing.Kind.ADDED && (method.access & Opcodes.ACC_PRIVATE) != 0 && onlyListedCall(part, listed)) owned.add(part);
		}
		return owned;
	}

	private boolean onlyListedCall(Listing.Method part, Set<String> listed) {
		String outer = part.owner().split("\\$", 2)[0];
		for (String path : game.patched.keySet()) {
			if (!path.equals(outer + ".class") && !path.startsWith(outer + "$")) continue;
			ClassNode node = game.after.readNode(path.substring(0, path.length() - 6));
			for (MethodNode method : node.methods) {
				if ((method.access & Opcodes.ACC_SYNTHETIC) != 0 || listed.contains(node.name + "#" + method.name + method.desc)) continue;
				for (Ref ref : Refs.of(node, method, game::addedAnonymous)) {
					if (ref.owner().equals(part.owner()) && (ref.name() + ref.desc()).equals(part.method())) return false;
				}
			}
		}
		return true;
	}

	/**
	 * A method that nothing tells about, and that needs one that something does, serves it: it goes into that one's seams.
	 *
	 * @return the silent methods that neither need such a method nor are needed by one
	 */
	private Set<Listing.Method> attach(Map<Listing.Method, Set<Listing.Method>> all, Map<String, Set<Listing.Method>> members) {
		Set<Listing.Method> needed = closure(telling.keySet(), all);
		Set<Listing.Method> lone = new TreeSet<>();
		for (Listing.Method part : silent.keySet()) {
			if (flagged.contains(part)) continue;
			Set<String> families = new TreeSet<>();
			for (Listing.Method other : closure(Set.of(part), all)) {
				telling.getOrDefault(other, Map.of()).values().forEach(families::addAll);
			}
			families.forEach(family -> members.get(family).add(part));
			if (families.isEmpty() && !needed.contains(part)) lone.add(part);
		}
		return lone;
	}

	private static Set<Listing.Method> closure(Set<Listing.Method> from, Map<Listing.Method, Set<Listing.Method>> needs) {
		Set<Listing.Method> closure = new TreeSet<>(from);
		Deque<Listing.Method> queue = new ArrayDeque<>(from);
		while (!queue.isEmpty()) {
			for (Listing.Method next : needs.getOrDefault(queue.poll(), Set.of())) {
				if (closure.add(next)) queue.add(next);
			}
		}
		return closure;
	}

	private static Map<String, Set<String>> byClass(Set<Listing.Method> methods) {
		Map<String, Set<String>> byClass = new TreeMap<>();
		methods.forEach(method -> byClass.computeIfAbsent(method.owner(), owner -> new TreeSet<>()).add(method.method()));
		return byClass;
	}

	private Map<String, Integer> totals(List<Seam> seams, Set<Listing.Method> always, int platforms, Set<Listing.Method> lone,
			Set<Listing.Method> owned) {
		Map<String, Integer> totals = new LinkedHashMap<>();
		totals.put("methods", listing.methods().size());
		for (Listing.Kind kind : Listing.Kind.values()) {
			totals.put("methods-" + kind.name().toLowerCase(java.util.Locale.ROOT),
					(int) listing.methods().stream().filter(method -> method.kind() == kind).count());
		}
		totals.put("seams", seams.size());
		totals.put("largestSeam", seams.stream().filter(seam -> !seam.id().equals(ALWAYS)).mapToInt(Seam::size).max().orElse(0));
		totals.put("always", always.size());
		totals.put("always-added", (int) always.stream().filter(method -> method.kind() == Listing.Kind.ADDED).count());
		totals.put("always-unseenNeed", flagged.size());
		totals.put("always-platforms", platforms);
		totals.put("silent", silent.size());
		totals.put("silent-alone", lone.size());
		totals.put("addedOwned", owned.size());
		return totals;
	}
}
