package io.github.cmdralph.fabricatedfml.core.names;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What the classes and members that a Forge jar names are called in the game that Fabric Loader runs. Classes are given by
 * Mojang's names, as internal names, and members by SRG names.
 *
 * <p>Most members have one name wherever they are declared. Where that isn't so, the table says it by owner too, for every
 * class that declares a member of that name: {@code by owner} below. Such a member's owner is looked for among the supertypes, and one that has a descriptor of its own in a mod, which only
 * the game's generic declaration leads to, is called as that declaration is.
 *
 * <p>The text has a line for each: {@code c class name}, {@code m member name}, {@code o owner member name} for a field and
 * {@code o owner member descriptor name} for a method, with {@code b} in place of {@code o} for a bridge. The lines of one
 * class are in the order of its members. {@code x name} is a class that only the client has, by its name in the game that
 * runs: unlike Mojang's names, that doesn't tell by its package.
 */
public final class Names {
	/** The names that this table is for. */
	private static final String VERSION = "names 1";

	/** What is known of the classes that a jar's code names, by the names that it uses. */
	@FunctionalInterface
	public interface Supertypes {
		/** The superclass and then the interfaces of {@code type}; nothing if it isn't known. */
		List<String> of(String type);
	}

	/** A method as one owner declares it, under a name that the table gives by owner. */
	record Overload(String owner, String descriptor, String target, boolean isBridge) {
		/**
		 * Which of two that a class has under one name a mixin means that gives no descriptor: the first of them in the class,
		 * as Mixin takes it, but not a bridge that stands before a method that is none.
		 */
		private Overload preferred(Overload later) {
			return isBridge && !later.isBridge ? later : this;
		}
	}

	private final Map<String, String> classes = new HashMap<>();
	/** {@link #classes} the other way. */
	private final Map<String, String> originals = new HashMap<>();
	private final Set<String> clientClasses = new HashSet<>();
	private final Map<String, String> members = new HashMap<>();
	private final Map<String, Map<String, String>> byOwner = new HashMap<>();
	/** The rows of {@link #byOwner} for methods, by name alone. */
	private final Map<String, List<Overload>> methods = new HashMap<>();

	private Names() {
	}

	/** @throws IllegalArgumentException if this isn't such a table */
	public static Names parse(String text) {
		if (!text.startsWith(VERSION + "\n")) throw new IllegalArgumentException("a table of names of another kind");
		Names names = new Names();
		for (String line : text.substring(VERSION.length() + 1).split("\n")) {
			String[] words = line.split(" ");
			boolean isNew = switch (words[0] + words.length) {
				case "c3" -> names.originals.put(words[2], words[1]) == null & names.classes.put(words[1], words[2]) == null;
				case "x2" -> names.clientClasses.add(words[1]);
				case "m3" -> names.members.put(words[1], words[2]) == null;
				case "o4" -> names.byOwner.computeIfAbsent(words[2], member -> new HashMap<>()).put(words[1], words[3]) == null;
				case "o5", "b5" -> names.byOwner.computeIfAbsent(words[2] + words[3], member -> new HashMap<>()).put(words[1], words[4]) == null;
				default -> throw new IllegalArgumentException("no line of a table of names: " + line);
			};
			if (!isNew) throw new IllegalArgumentException("named twice: " + line);
			if (words.length == 5) {
				names.methods.computeIfAbsent(words[2], name -> new ArrayList<>()).add(new Overload(words[1], words[3], words[4], words[0].equals("b")));
			}
		}
		return names;
	}

	/** @param name an internal name; arrays aren't */
	public String type(String name) {
		return classes.getOrDefault(name, name);
	}

	/** The name that Forge mods have for the class that the game calls {@code name}; {@code name} where the two don't differ. */
	public String original(String name) {
		return originals.getOrDefault(name, name);
	}

	/** The classes that a dedicated server doesn't have, by their names in the game that runs. */
	public Set<String> clientClasses() {
		return Collections.unmodifiableSet(clientClasses);
	}

	/** Whether the game has a class of this name. */
	public boolean isGame(String type) {
		return classes.containsKey(type);
	}

	public String descriptor(String descriptor) {
		StringBuilder mapped = new StringBuilder(descriptor.length());
		for (int at = 0; at < descriptor.length(); at++) {
			char letter = descriptor.charAt(at);
			mapped.append(letter);
			if (letter != 'L') continue;
			int end = descriptor.indexOf(';', at);
			if (end < 0) throw new IllegalArgumentException("no descriptor: " + descriptor);
			mapped.append(type(descriptor.substring(at + 1, end))).append(';');
			at = end;
		}
		return mapped.toString();
	}

	public String method(String owner, String name, String descriptor, Supertypes supertypes) {
		return member(owner, name, name + descriptor, supertypes);
	}

	/**
	 * What a method is called that is named without its whole descriptor, as a mixin's selector may. The nearest class
	 * above that declares the name decides, by its first method of it that is no bridge.
	 *
	 * @param parameters as much of the descriptor as is written, from its start; empty where none is
	 */
	public String methodStarting(String owner, String name, String parameters, Supertypes supertypes) {
		Overload found = declared(owner, name, parameters, supertypes);
		return found == null ? member(name) : found.target();
	}

	/** The method that {@link #methodStarting} takes its name from; null where the table lists none above the owner. */
	Overload declared(String owner, String name, String parameters, Supertypes supertypes) {
		Map<String, Overload> owners = new HashMap<>();
		for (Overload overload : methods.getOrDefault(name, List.of())) {
			if (overload.descriptor().startsWith(parameters)) owners.merge(overload.owner(), overload, Overload::preferred);
		}
		return owners.isEmpty() ? null : find(owner, owners, supertypes);
	}

	public String field(String owner, String name, Supertypes supertypes) {
		return member(owner, name, name, supertypes);
	}

	/** Whether the table says by owner what methods of this name are called. */
	boolean isListed(String name) {
		return methods.containsKey(name);
	}

	/** Whether the game calls methods of this name differently from class to class. */
	public boolean hasSeveralNames(String name) {
		return methods.getOrDefault(name, List.of()).stream().anyMatch(overload -> !overload.target().equals(member(name)));
	}

	/** Whether this is the SRG name of a member. */
	public boolean isMember(String name) {
		return members.containsKey(name);
	}

	/** What a member is called whose owner nobody knows, as when a mod asks for it by reflection. */
	public String member(String name) {
		return members.getOrDefault(name, name);
	}

	/**
	 * What a member may be called by those who don't say whose it is.
	 *
	 * @param descriptor a method's, or null for a field
	 */
	public Set<String> candidates(String name, String descriptor) {
		Map<String, String> owners = byOwner.get(descriptor == null ? name : name + descriptor);
		return owners == null ? Set.of(member(name)) : new TreeSet<>(owners.values());
	}

	private String member(String owner, String name, String key, Supertypes supertypes) {
		Map<String, String> owners = byOwner.get(key);
		String found = owners == null ? null : find(owner, owners, supertypes);
		return found != null ? found : member(name);
	}

	/** Where the JVM would find the member: in the class, its superclasses, and only then in interfaces. */
	private static <T> T find(String owner, Map<String, T> owners, Supertypes supertypes) {
		Set<String> seen = new HashSet<>();
		Deque<String> left = new ArrayDeque<>(List.of(owner));
		while (!left.isEmpty()) {
			String type = left.pop();
			if (!seen.add(type)) continue;
			T found = owners.get(type);
			if (found != null) return found;
			List<String> above = supertypes.of(type);
			for (int i = above.size() - 1; i >= 0; i--) left.push(above.get(i));
		}
		return null;
	}
}
