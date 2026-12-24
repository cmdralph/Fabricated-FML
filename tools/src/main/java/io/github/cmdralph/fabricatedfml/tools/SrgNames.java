package io.github.cmdralph.fabricatedfml.tools;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * What Forge's patches call things, read backwards from the table of names: classes as Mojang does, members by their SRG
 * names, or by the name they have in the game where SRG leaves it as it is. A class the table has no row for keeps its
 * name, and one nested in a class that has a row is named after that.
 */
public final class SrgNames implements SourceNames {
	/** The shapes of the names Intermediary gives: none of them is ever written in a patch. */
	private static final Pattern METHOD = Pattern.compile("(?:method|comp)_\\d+");
	private static final Pattern FIELD = Pattern.compile("(?:field|comp)_\\d+");
	private static final Pattern SRG_METHOD = Pattern.compile("m_\\d+_");
	private static final Pattern SRG_FIELD = Pattern.compile("f_\\d+_");

	private final Map<String, String> mojang = new HashMap<>();
	private final Map<String, String> game = new HashMap<>();
	private final Map<String, Set<String>> methods = new HashMap<>();
	private final Map<String, Set<String>> fields = new HashMap<>();
	private final Set<String> known = new TreeSet<>();

	private SrgNames() {
	}

	/**
	 * @param table as the {@code names} program writes it
	 * @throws IllegalArgumentException if it isn't such a table
	 */
	public static SrgNames parse(String table) {
		// Reads it all as the game does, which refuses what isn't a table.
		Names.parse(table);
		SrgNames names = new SrgNames();
		table.lines().skip(1).forEach(line -> {
			String[] words = line.split(" ");
			switch (words[0]) {
				case "c" -> {
					names.game.put(words[1], words[2]);
					names.mojang.put(words[2], words[1]);
				}
				case "m" -> names.member(SRG_FIELD.matcher(words[1]).matches() ? names.fields : names.methods, words[1], words[2]);
				// The classes that only the client has: nothing a patch calls them.
				case "x" -> {
				}
				default -> {
					boolean method = words.length == 5;
					names.member(method ? names.methods : names.fields, words[2], words[words.length - 1]);
				}
			}
		});
		return names;
	}

	private void member(Map<String, Set<String>> members, String source, String name) {
		known.add(source);
		members.computeIfAbsent(name, key -> new TreeSet<>()).add(source);
	}

	@Override
	public String type(String name) {
		return nested(mojang, name);
	}

	/** What a class that the patches name is called in the game. */
	public String game(String name) {
		return nested(game, name);
	}

	/** By the longest part of the name, up to a {@code $}, that has a row. */
	private static String nested(Map<String, String> rows, String name) {
		for (int end = name.length(); end > 0; end = name.lastIndexOf('$', end - 1)) {
			String row = rows.get(name.substring(0, end));
			if (row != null) return row + name.substring(end);
		}
		return name;
	}

	@Override
	public Set<String> method(String name) {
		return member(methods, METHOD, name);
	}

	@Override
	public Set<String> field(String name) {
		return member(fields, FIELD, name);
	}

	private static Set<String> member(Map<String, Set<String>> members, Pattern obfuscated, String name) {
		Set<String> sources = members.getOrDefault(name, Set.of());
		if (obfuscated.matcher(name).matches()) {
			if (sources.isEmpty()) throw new IllegalStateException("No name of the patches stands for " + name);
			return sources;
		}
		// The platform may give a member of its own the same name.
		Set<String> either = new TreeSet<>(sources);
		either.add(name);
		return either;
	}

	/** Whether the table has a member that SRG calls this. */
	public boolean knows(String source) {
		return known.contains(source);
	}
}
