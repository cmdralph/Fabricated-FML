package io.github.cmdralph.fabricatedfml.tools.names;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The table that core's {@code names/Names} reads, made of the game.
 *
 * @param clientOnly   how many classes only the client has
 * @param severalNames the SRG names that stand for more than one name in the game
 */
record NameTable(String text, int classes, int members, int byOwner, int clientOnly, Set<String> severalNames) {
	private static final Pattern SRG = Pattern.compile("[mf]_\\d+_");
	/** What follows a class's name where all that is nested further has a name that code writes. */
	private static final Pattern NAMED = Pattern.compile("(\\$[^$\\d][^$]*)+");

	/**
	 * @param clientOnly the classes that only the client has, by their names in the game that runs
	 * @param patched    the classes that the platform's patched jar holds, by Mojang's names
	 */
	static NameTable of(Game game, Set<String> clientOnly, Set<String> patched) throws TableException {
		Set<String> ofClient = new TreeSet<>(clientOnly);
		Map<String, String> nested = nested(game, patched, ofClient);
		StringBuilder text = new StringBuilder("names 1\n");
		int classes = 0;
		Map<String, Set<String>> named = new TreeMap<>();
		for (Game.Type type : game.types().values()) {
			if (!type.name().equals(type.runtime())) {
				text.append("c ").append(type.name()).append(' ').append(type.runtime()).append('\n');
				classes++;
			}
			for (Game.Declaration declaration : declarations(type).toList()) {
				if (SRG.matcher(declaration.name()).matches()) {
					named.computeIfAbsent(declaration.name(), name -> new TreeSet<>()).add(declaration.runtimeName());
				}
			}
		}
		nested.forEach((name, runtime) -> text.append("c ").append(name).append(' ').append(runtime).append('\n'));
		classes += nested.size();
		Map<String, String> members = new TreeMap<>();
		Set<String> severalNames = new TreeSet<>();
		for (Map.Entry<String, Set<String>> each : named.entrySet()) {
			if (each.getValue().size() > 1) severalNames.add(each.getKey());
			members.put(each.getKey(), each.getValue().size() == 1 ? each.getValue().iterator().next() : firstDeclared(game, each.getKey()));
		}
		members.forEach((name, runtime) -> text.append("m ").append(name).append(' ').append(runtime).append('\n'));
		// A name that stands for several, the plain ones among them, is listed wherever it is declared, so that a search
		// for it stops at the class that it is asked of.
		Map<String, Set<String>> spread = game.types().values().stream().flatMap(NameTable::declarations)
				.filter(declaration -> !declaration.isInitializer())
				.collect(Collectors.groupingBy(Game.Declaration::name, Collectors.mapping(Game.Declaration::runtimeName, Collectors.toSet())));
		// In the order of a class's members, in which core finds the first one of a name.
		Set<String> byOwner = new LinkedHashSet<>();
		for (Game.Type type : game.types().values()) {
			declarations(type).filter(declaration -> !declaration.isInitializer()).forEach(declaration -> {
				if (spread.get(declaration.name()).size() == 1
						&& declaration.runtimeName().equals(members.getOrDefault(declaration.name(), declaration.name()))) {
					return;
				}
				byOwner.add((declaration.isBridge() ? "b " : "o ") + type.name() + ' ' + declaration.name()
						+ (declaration.isMethod() ? " " + declaration.descriptor() : "") + ' ' + declaration.runtimeName());
			});
		}
		byOwner.forEach(line -> text.append(line).append('\n'));
		ofClient.forEach(name -> text.append("x ").append(name).append('\n'));
		return new NameTable(text.toString(), classes, members.size(), byOwner.size(), ofClient.size(), Collections.unmodifiableSet(severalNames));
	}

	/**
	 * The named classes that patches nest in the game's, which Intermediary has no name for: each is called after the class
	 * around it, so that its package stays that class's. Anonymous and local classes get no row, as their numbers are those
	 * of one compiler's run, and no code but their own names them.
	 *
	 * @param ofClient gets those that only the client has
	 */
	private static Map<String, String> nested(Game game, Set<String> patched, Set<String> ofClient) throws TableException {
		Set<String> taken = game.types().values().stream().map(Game.Type::runtime).collect(Collectors.toSet());
		Map<String, String> rows = new TreeMap<>();
		for (String name : new TreeSet<>(patched)) {
			if (game.types().containsKey(name)) continue;
			int end = name.lastIndexOf('$');
			while (end > 0 && !game.types().containsKey(name.substring(0, end))) end = name.lastIndexOf('$', end - 1);
			if (end <= 0 || !NAMED.matcher(name.substring(end)).matches()) continue;
			Game.Type around = game.types().get(name.substring(0, end));
			if (around.name().equals(around.runtime())) continue;
			String runtime = around.runtime() + name.substring(end);
			if (taken.contains(runtime) || game.types().containsKey(runtime)) {
				throw new TableException("The class " + name + " that a patch adds would be called " + runtime + ", as a class of the game is");
			}
			rows.put(name, runtime);
			if (ofClient.contains(around.runtime())) ofClient.add(runtime);
		}
		return rows;
	}

	private static Stream<Game.Declaration> declarations(Game.Type type) {
		return Stream.concat(type.fields().stream(), type.methods().stream());
	}

	/**
	 * The name for those who can't be told apart by owner and descriptor: that of the method which the others override. A few
	 * SRG names are those of methods that have nothing to do with each other, whose descriptors differ: of these, the one that
	 * the most classes of the game have.
	 */
	private static String firstDeclared(Game game, String name) throws TableException {
		Map<String, List<Game.Declaration>> declaring = new TreeMap<>();
		for (Game.Type type : game.types().values()) {
			List<Game.Declaration> found = declarations(type).filter(declaration -> declaration.name().equals(name)).toList();
			if (!found.isEmpty()) declaring.put(type.name(), found);
		}
		if (declaring.values().stream().flatMap(List::stream).anyMatch(declaration -> !declaration.isMethod())) {
			throw noOneName(name, declaring, declaring.keySet());
		}
		List<String> first = declaring.keySet().stream()
				.filter(owner -> game.lineage(owner).stream().noneMatch(above -> !above.name().equals(owner) && declaring.containsKey(above.name())))
				.toList();
		// By name in the game: the classes that first declare a method of it, and the descriptors there.
		Map<String, Set<String>> owners = new TreeMap<>();
		Map<String, Set<String>> descriptors = new TreeMap<>();
		for (String owner : first) {
			for (Game.Declaration declaration : declaring.get(owner)) {
				owners.computeIfAbsent(declaration.runtimeName(), runtime -> new TreeSet<>()).add(owner);
				descriptors.computeIfAbsent(declaration.runtimeName(), runtime -> new TreeSet<>()).add(declaration.descriptor());
			}
			if (declaring.get(owner).stream().map(Game.Declaration::runtimeName).distinct().count() > 1) throw noOneName(name, declaring, first);
		}
		if (owners.size() == 1) return owners.keySet().iterator().next();
		if (descriptors.values().stream().mapToInt(Set::size).sum() != descriptors.values().stream().flatMap(Set::stream).distinct().count()) {
			throw noOneName(name, declaring, first);
		}
		Map<String, Long> heirs = new TreeMap<>();
		owners.forEach((runtime, of) -> heirs.put(runtime,
				game.types().keySet().stream().filter(type -> game.lineage(type).stream().anyMatch(above -> of.contains(above.name()))).count()));
		long most = Collections.max(heirs.values());
		List<String> widest = heirs.keySet().stream().filter(runtime -> heirs.get(runtime) == most).toList();
		if (widest.size() > 1) throw noOneName(name, declaring, first);
		return widest.get(0);
	}

	private static TableException noOneName(String name, Map<String, List<Game.Declaration>> declaring, Iterable<String> owners) {
		List<String> methods = new ArrayList<>();
		for (String owner : owners) {
			for (Game.Declaration declaration : declaring.get(owner)) {
				methods.add(owner + "." + declaration.descriptor() + " is " + declaration.runtimeName());
			}
		}
		return new TableException("No one method of " + name + " is the one that the others override:\n  "
				+ methods.stream().sorted().collect(Collectors.joining("\n  ")));
	}
}
