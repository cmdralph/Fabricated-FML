package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.forge.ForgePasses;
import io.github.cmdralph.fabricatedfml.core.forge.RefusedClassException;
import io.github.cmdralph.fabricatedfml.core.forge.Side;
import io.github.cmdralph.fabricatedfml.core.forge.WrongSideException;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;
import io.github.cmdralph.fabricatedfml.tools.SrgNames;

/**
 * What is left of making Forge's renamed game the one that the generators read. The table of names has no row for the
 * anonymous classes that patches nest in the game's, so those keep Mojang's name although the class around them has
 * another: they get its name, as a nest is one package. Forge compiled its classes again, which names the lambdas anew, so
 * each gets the name of the game's lambda that the pairs say it is. And the enums that Forge makes extensible get the
 * {@code create} methods that Forge writes while it loads them.
 */
public final class PreparedGame {
	/** Behind the name of an added class that another has, as {@link NestedClasses#align} puts it. */
	private static final String ADDED = "_added";
	/** Behind the name of a lambda that no pair names, where one of the game's has it. */
	private static final String OWN = "$ffml";

	private PreparedGame() {
	}

	/**
	 * @param vanilla the game's files
	 * @param patched the patched game's, as renamed by the table
	 * @param lambdas the text of {@code lambdas.json}: by patched class, which of its lambdas is which of the plain one's
	 */
	public static Map<String, byte[]> prepare(Map<String, byte[]> vanilla, Map<String, byte[]> patched, SrgNames names, String lambdas)
			throws IOException {
		Map<String, String> renames = new TreeMap<>();
		Set<String> used = new HashSet<>();
		for (String path : patched.keySet()) {
			if (!path.endsWith(".class") || vanilla.containsKey(path)) continue;
			String name = path.substring(0, path.length() - 6);
			String game = names.game(name);
			if (game.equals(name)) continue;
			// A number Mojang's compiler gave may be another class's among Intermediary's.
			while (vanilla.containsKey(game + ".class") || patched.containsKey(game + ".class") || !used.add(game)) game += ADDED;
			renames.put(name, game);
		}
		lambdas(vanilla, patched, renames, lambdas);
		if (renames.isEmpty()) return patched;

		SimpleRemapper remapper = new SimpleRemapper(Opcodes.ASM9, renames);
		Map<String, byte[]> prepared = new TreeMap<>();
		patched.forEach((path, bytes) -> {
			if (!path.endsWith(".class")) {
				prepared.put(path, bytes);
				return;
			}
			String name = path.substring(0, path.length() - 6);
			ClassWriter writer = new ClassWriter(0);
			new ClassReader(bytes).accept(new ClassRemapper(writer, remapper), 0);
			prepared.put(renames.getOrDefault(name, name) + ".class", writer.toByteArray());
		});
		return prepared;
	}

	/**
	 * Writes the {@code create} methods of the game's extensible enums, as Forge does when it loads them, so that the
	 * recipes made of the patched game carry them: nothing changes the game's classes later.
	 *
	 * @param game       the game's classes by entry, which are changed
	 * @param supertypes knows the classes of the game and of Forge
	 */
	static void writeFactories(Map<String, byte[]> game, Names.Supertypes supertypes) throws GameException {
		// Of what Forge does to classes, only this is done to a class of the game on a client.
		ForgePasses passes = new ForgePasses(Side.CLIENT, supertypes);
		for (Map.Entry<String, byte[]> file : game.entrySet()) {
			if (!file.getKey().startsWith("net/minecraft/") || !file.getKey().endsWith(".class")) continue;
			if ((new ClassReader(file.getValue()).getAccess() & Opcodes.ACC_ENUM) == 0) continue;
			try {
				file.setValue(passes.apply(file.getValue()));
			} catch (RefusedClassException | WrongSideException e) {
				throw new GameException("An enum of the patched game can't be extended: " + e.getMessage(), e);
			}
		}
	}

	/** Adds the new names of lambdas to the renames, keyed as {@link SimpleRemapper} takes a method's. */
	private static void lambdas(Map<String, byte[]> vanilla, Map<String, byte[]> patched, Map<String, String> renames, String lambdas)
			throws IOException {
		Map<String, Object> classes;
		try {
			classes = Json.parseObject(lambdas, Integer.MAX_VALUE);
		} catch (JsonException e) {
			throw new IOException("The pairs of the lambdas can't be read: " + e.getMessage(), e);
		}
		for (Map.Entry<String, Object> entry : classes.entrySet()) {
			String type = entry.getKey();
			byte[] after = patched.get(type + ".class");
			byte[] before = vanilla.get(renames.getOrDefault(type, type) + ".class");
			if (!(entry.getValue() instanceof Map<?, ?> pairs) || !(pairs.get("paired") instanceof Map<?, ?> paired)
					|| !(pairs.get("patchedOnly") instanceof List<?> fresh) || after == null) {
				throw new IOException("The pairs of the lambdas don't fit the patched game at " + type + ": make both again");
			}
			rename(type, methods(after), before == null ? Set.of() : methods(before), paired, fresh, renames);
		}
	}

	/** A class's methods as name and descriptor. */
	private static Set<String> methods(byte[] bytes) {
		ClassNode node = NestedClasses.node(bytes, ClassReader.SKIP_CODE);
		Set<String> methods = new TreeSet<>();
		node.methods.forEach(method -> methods.add(method.name + method.desc));
		return methods;
	}

	private static void rename(String type, Set<String> after, Set<String> before, Map<?, ?> paired, List<?> fresh,
			Map<String, String> renames) throws IOException {
		Map<String, String> wanted = new LinkedHashMap<>();
		for (Map.Entry<?, ?> pair : paired.entrySet()) {
			String own = String.valueOf(pair.getKey());
			String games = String.valueOf(pair.getValue());
			if (!after.contains(own) || !before.contains(games)) {
				throw new IOException("The pairs of the lambdas name " + own + " and " + games + " of " + type + ", which aren't both there");
			}
			wanted.put(own, games.substring(0, games.indexOf('(')));
		}
		for (Object own : fresh) {
			String method = String.valueOf(own);
			if (before.contains(method)) wanted.put(method, method.substring(0, method.indexOf('(')) + OWN);
		}
		Set<String> taken = new HashSet<>(after);
		taken.removeAll(wanted.keySet());
		wanted.forEach((method, name) -> {
			String desc = method.substring(method.indexOf('('));
			String free = name;
			while (!taken.add(free + desc)) free += OWN;
			if (!method.equals(free + desc)) renames.put(type + "." + method, free);
		});
	}
}
