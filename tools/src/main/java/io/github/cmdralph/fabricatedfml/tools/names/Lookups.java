package io.github.cmdralph.fabricatedfml.tools.names;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Asks core's lookup, as renaming does, for every member that code can reach through a class of the game, its own and those it
 * inherits, and for those of a method with several names through a mod's subclass too.
 */
final class Lookups {
	/** How many wrong lookups a failure names. */
	private static final int SHOWN = 20;

	private final Game game;
	private final Names names;
	private final List<String> wrong = new ArrayList<>();

	private Lookups(Game game, Names names) {
		this.game = game;
		this.names = names;
	}

	/** @throws TableException naming the lookups that don't give the name in the game */
	static void check(Game game, Names names, Set<String> severalNames) throws TableException {
		Lookups lookups = new Lookups(game, names);
		for (Game.Type type : game.types().values()) {
			lookups.check(type, severalNames);
			lookups.checkByName(type);
		}
		report("Looking up the table's names is wrong", lookups.wrong);
	}

	static void report(String what, List<String> wrong) throws TableException {
		if (wrong.isEmpty()) return;
		throw new TableException(what + " in " + wrong.size() + " places:\n  " + String.join("\n  ", wrong.subList(0, Math.min(SHOWN, wrong.size()))));
	}

	private void check(Game.Type type, Set<String> severalNames) {
		for (List<Game.Declaration> declared : List.of(type.fields(), type.methods())) {
			for (Game.Declaration each : declared) {
				String descriptor = names.descriptor(each.descriptor());
				if (!descriptor.equals(each.runtimeDescriptor())) {
					wrong.add(type.name() + "." + each.name() + " is " + each.runtimeDescriptor() + " and looked up as " + descriptor);
				}
			}
		}
		for (Game.Declaration field : fields(type).values()) expect(type.name(), field, game::supertypes);
		Map<String, Game.Declaration> methods = methods(type);
		for (Game.Declaration method : methods.values()) expect(type.name(), method, game::supertypes);
		if (type.methods().stream().noneMatch(method -> severalNames.contains(method.name()))) return;
		String mod = "a mod's subclass of " + type.name();
		List<String> above = type.isInterface() ? List.of("java/lang/Object", type.name()) : List.of(type.name());
		Names.Supertypes supertypes = name -> name.equals(mod) ? above : game.supertypes(name);
		for (Game.Declaration method : methods.values()) {
			if (severalNames.contains(method.name())) expect(mod, method, supertypes);
		}
	}

	/**
	 * Asks for each method by its name alone and with its parameters, as a mixin's selector does. It means the first one
	 * in the class that is no bridge, and a bridge only where the class has nothing else of the name.
	 */
	private void checkByName(Game.Type type) {
		Map<String, Game.Declaration> meant = new LinkedHashMap<>();
		for (boolean isBridge : new boolean[] {false, true}) {
			for (Game.Declaration method : type.methods()) {
				if (method.isInitializer() || method.isBridge() != isBridge) continue;
				meant.putIfAbsent(method.name(), method);
				meant.putIfAbsent(method.name() + method.descriptor().substring(0, method.descriptor().indexOf(')') + 1), method);
			}
		}
		meant.forEach((key, method) -> {
			String found = names.methodStarting(type.name(), method.name(), key.substring(method.name().length()), game::supertypes);
			if (!found.equals(method.runtimeName())) {
				wrong.add(type.name() + "." + key + " is " + method.runtimeName() + " and looked up by name as " + found);
			}
		});
	}

	private void expect(String owner, Game.Declaration member, Names.Supertypes supertypes) {
		String found = member.isMethod() ? names.method(owner, member.name(), member.descriptor(), supertypes)
				: names.field(owner, member.name(), supertypes);
		if (!found.equals(member.runtimeName())) {
			wrong.add(owner + "." + member.key() + " is " + member.runtimeName() + " and looked up as " + found);
		}
	}

	/** The fields that a name leads to from a class, in the JVM's order: its own, its interfaces', its superclass's. */
	private Map<String, Game.Declaration> fields(Game.Type type) {
		Map<String, Game.Declaration> found = new LinkedHashMap<>();
		List<String> order = Game.walk(type.name(), name -> {
			Game.Type next = game.types().get(name);
			if (next == null) return List.of();
			List<String> above = new ArrayList<>(next.interfaces());
			if (next.superName() != null) above.add(next.superName());
			return above;
		});
		for (String name : order) {
			Game.Type next = game.types().get(name);
			if (next == null) continue;
			for (Game.Declaration field : next.fields()) {
				if (next == type || !field.is(Opcodes.ACC_PRIVATE)) found.putIfAbsent(field.key(), field);
			}
		}
		return found;
	}

	/**
	 * The methods that a name and descriptor lead to from a class: its own, its superclasses', and else that of the nearest
	 * interface. Interfaces pass no static methods on.
	 */
	private Map<String, Game.Declaration> methods(Game.Type type) {
		Map<String, Game.Declaration> found = new LinkedHashMap<>();
		List<Game.Type> lineage = game.lineage(type.name());
		for (Game.Type next : lineage) {
			if (next != type && next.isInterface()) continue;
			for (Game.Declaration method : next.methods()) {
				if (!method.isInitializer() && (next == type || !method.is(Opcodes.ACC_PRIVATE))) found.putIfAbsent(method.key(), method);
			}
		}
		Map<String, Map<String, Game.Declaration>> inherited = new LinkedHashMap<>();
		for (Game.Type next : lineage) {
			if (next == type || !next.isInterface()) continue;
			for (Game.Declaration method : next.methods()) {
				if (method.isInitializer() || method.is(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC) || found.containsKey(method.key())) continue;
				inherited.computeIfAbsent(method.key(), key -> new LinkedHashMap<>()).put(next.name(), method);
			}
		}
		inherited.forEach((key, byOwner) -> {
			List<Game.Declaration> nearest = byOwner.entrySet().stream()
					.filter(one -> byOwner.keySet().stream().noneMatch(other -> !other.equals(one.getKey())
							&& game.lineage(other).stream().anyMatch(above -> above.name().equals(one.getKey()))))
					.map(Map.Entry::getValue)
					.toList();
			if (nearest.stream().map(Game.Declaration::runtimeName).distinct().count() > 1) {
				wrong.add(type.name() + "." + key + " is inherited under more than one name");
			}
			found.put(key, nearest.get(0));
		});
		return found;
	}
}
