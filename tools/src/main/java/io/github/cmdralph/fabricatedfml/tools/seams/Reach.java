package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.translate.FileTriggers;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/** Which mods hit a trigger. */
final class Reach {
	private static final String BUS = "net/neoforged/bus/";

	private final Game game;
	/** The classes of every jar given, for a mod that builds on another's. */
	private final Map<String, List<String>> libraries = new HashMap<>();
	/** Each event of the platform with those below it. */
	private final Map<String, Set<String>> below = new HashMap<>();

	Reach(Game game, Facts facts, List<ModFacts> jars) {
		this.game = game;
		jars.forEach(jar -> jar.supertypes().forEach(libraries::putIfAbsent));
		for (String type : game.platformClasses()) {
			if (!facts.isEvent(type)) continue;
			for (String above = type; above != null && !above.startsWith(BUS); above = superName(above)) {
				below.computeIfAbsent(above, name -> new HashSet<>()).add(type);
			}
		}
	}

	private String superName(String type) {
		ClassIndex.ClassInfo info = game.after.get(type);
		return info == null || info.superName() == null || info.superName().startsWith("java/") ? null : info.superName();
	}

	boolean hits(ModFacts mod, Trigger trigger) {
		return switch (trigger.type()) {
			case EVENT, REGISTRATION -> hearsEvent(mod, trigger.name());
			case CLASS -> mod.named().contains(trigger.name());
			case DATA -> mod.data().contains(trigger.name());
			case MEMBER, KEY, STATE -> {
				int dot = trigger.name().lastIndexOf('.');
				String owner = trigger.name().substring(0, dot);
				yield mod.members().getOrDefault(trigger.name().substring(dot + 1), Set.of()).stream()
						.anyMatch(used -> isBelow(mod, used, owner, new HashSet<>()));
			}
			case EXTENSION, OVERRIDE -> mod.methods().getOrDefault(trigger.name(), Set.of()).stream()
					.anyMatch(type -> trigger.on().stream().anyMatch(above -> isBelow(mod, type, above, new HashSet<>())));
		};
	}

	/** Whether a mod hits a trigger as the launch writes it in {@code hooks.json}. */
	boolean hits(ModFacts mod, String trigger) {
		if (trigger.startsWith(FileTriggers.PREFIX)) return mod.data().contains(trigger.substring(FileTriggers.PREFIX.length()));
		if (trigger.startsWith(Seams.MIXED) || trigger.startsWith(Seams.ENUM)) return mod.marks().contains(trigger);
		if (Trigger.isConstructor(trigger)) {
			int dot = trigger.indexOf('.');
			return mod.members().getOrDefault(trigger.substring(dot + 1), Set.of()).contains(trigger.substring(0, dot));
		}
		if (trigger.indexOf('(') >= 0) return mod.methods().containsKey(trigger);
		int dot = trigger.indexOf('.');
		if (dot < 0) return mod.used().contains(trigger);
		String owner = trigger.substring(0, dot);
		return mod.members().getOrDefault(trigger.substring(dot + 1), Set.of()).stream()
				.anyMatch(used -> isBelow(mod, used, owner, new HashSet<>()));
	}

	/** Naming the event or one below it, or listening to one above it. */
	private boolean hearsEvent(ModFacts mod, String event) {
		if (below.getOrDefault(event, Set.of(event)).stream().anyMatch(mod.named()::contains)) return true;
		for (String above = superName(event); above != null && !above.startsWith(BUS); above = superName(above)) {
			if (mod.listened().contains(above)) return true;
		}
		return false;
	}

	private boolean isBelow(ModFacts mod, String type, String above, Set<String> seen) {
		if (type.equals(above)) return true;
		if (!seen.add(type)) return false;
		List<String> supertypes = mod.supertypes().get(type);
		if (supertypes == null) supertypes = game.after.supertypes(type);
		if (supertypes == null) supertypes = libraries.get(type);
		if (supertypes == null) return false;
		for (String one : new ArrayList<>(supertypes)) {
			if (isBelow(mod, one, above, seen)) return true;
		}
		return false;
	}
}
