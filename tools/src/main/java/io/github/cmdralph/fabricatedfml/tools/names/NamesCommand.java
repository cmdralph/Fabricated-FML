package io.github.cmdralph.fabricatedfml.tools.names;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Options;

/**
 * Makes the table of names of a Forge version. {@code ci/names_inputs.py} fetches {@code --tsrg}, {@code --mojang},
 * {@code --intermediary}, {@code --obf} and {@code --server}, the server's classes as Mojang ships them, which tell what only
 * the client has; {@code --renamed} takes the jars that Fabric Loader wrote when the game ran, and proves the table against
 * them. {@code --patched} takes the jar that the platform's installer patched, for the named classes that the patches nest
 * in the game's. No table is written that fails a check.
 */
public final class NamesCommand {
	private NamesCommand() {
	}

	public static void run(Options options) throws IOException {
		Mappings mappings = Mappings.read(options.path("mojang"), options.path("tsrg"), options.path("intermediary"));
		Map<String, JarClass> client = JarClass.read(options.path("obf"));
		Game game = Game.join(client, mappings);
		Set<String> patched = options.has("patched") ? classNames(options.path("patched")) : Set.of();
		NameTable table = NameTable.of(game, clientOnly(client, JarClass.read(options.path("server")), mappings), patched);
		Names names = Names.parse(table.text());
		Lookups.check(game, names, table.severalNames());
		if (options.has("renamed")) Proof.check(game, names, options.paths("renamed"));
		Path out = options.path("out").toAbsolutePath();
		Files.createDirectories(out.getParent());
		byte[] text = table.text().getBytes(StandardCharsets.UTF_8);
		Files.write(out, text);
		System.out.printf("%d classes, %d of the client only, %d members, %d by owner, %d SRG names with several names; %d bytes%s%n",
				table.classes(), table.clientOnly(), table.members(), table.byOwner(), table.severalNames().size(), text.length,
				options.has("renamed") ? "; as in the renamed game" : "; not compared with a renamed game");
	}

	/** The names of the classes that a jar holds; its code isn't read. */
	private static Set<String> classNames(Path jar) throws IOException {
		return Jars.read(List.of(jar)).keySet().stream().filter(entry -> entry.endsWith(".class") && !entry.startsWith("META-INF/"))
				.map(entry -> entry.substring(0, entry.length() - ".class".length())).collect(Collectors.toSet());
	}

	/** The classes that the client's jar has and the server's lacks, by their names in the game that runs. */
	private static Set<String> clientOnly(Map<String, JarClass> client, Map<String, JarClass> server, Mappings mappings) throws TableException {
		// The obfuscated names of one version are the same on both sides.
		if (!client.keySet().containsAll(server.keySet())) {
			throw new TableException("The inputs are not of one version: the server's jar has classes that the client's lacks");
		}
		return client.keySet().stream().filter(name -> !server.containsKey(name)).map(name -> mappings.classes().getOrDefault(name, name))
				.collect(Collectors.toSet());
	}
}
