package io.github.cmdralph.fabricatedfml.tools.names;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Compares the table with the game that Fabric Loader renamed: every declaration, looked up as renaming does, is the member at
 * the same place there, so nothing that the table names is missing and nothing there is out of its reach.
 */
final class Proof {
	private Proof() {
	}

	/** @param jars renamed game jars, which between them have every class; a server's jar lacks the client's */
	static void check(Game game, Names names, List<Path> jars) throws IOException {
		Map<String, Game.Type> byRuntime = new HashMap<>();
		for (Game.Type type : game.types().values()) byRuntime.put(type.runtime(), type);
		Set<String> seen = new HashSet<>();
		List<String> wrong = new ArrayList<>();
		for (Path jar : jars) {
			for (JarClass renamed : JarClass.read(jar).values()) {
				Game.Type type = byRuntime.get(renamed.name());
				if (type == null) {
					wrong.add(jar + " has " + renamed.name() + ", which is no class of the game");
					continue;
				}
				seen.add(type.name());
				List<String> fields = type.fields().stream()
						.map(field -> names.field(type.name(), field.name(), game::supertypes) + " " + names.descriptor(field.descriptor()))
						.toList();
				List<String> methods = type.methods().stream()
						.map(method -> names.method(type.name(), method.name(), method.descriptor(), game::supertypes) + " "
								+ names.descriptor(method.descriptor()))
						.toList();
				compare(jar, type, fields, renamed.fields(), wrong);
				compare(jar, type, methods, renamed.methods(), wrong);
			}
		}
		for (Game.Type type : game.types().values()) {
			if (!seen.contains(type.name())) wrong.add("No renamed jar has " + type.runtime() + ", which is " + type.name());
		}
		Lookups.report("The renamed game differs from the table", wrong);
	}

	private static void compare(Path jar, Game.Type type, List<String> table, List<JarClass.Member> renamed, List<String> wrong) {
		List<String> members = renamed.stream().map(member -> member.name() + " " + member.descriptor()).toList();
		if (table.equals(members)) return;
		int at = 0;
		while (at < table.size() && at < members.size() && table.get(at).equals(members.get(at))) at++;
		wrong.add(type.name() + ": the table has " + (at < table.size() ? table.get(at) : "no more members") + " where " + jar + " has "
				+ (at < members.size() ? members.get(at) : "no more members"));
	}
}
