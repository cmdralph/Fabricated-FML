package io.github.cmdralph.fabricatedfml.tools.names;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.tools.Options;

/**
 * Makes the table of names of a Forge version. {@code ci/names_inputs.py} fetches {@code --tsrg}, {@code --mojang},
 * {@code --intermediary} and {@code --obf}; {@code --renamed} takes the jars that Fabric Loader wrote when the game ran, and
 * proves the table against them. No table is written that fails a check.
 */
public final class NamesCommand {
	private NamesCommand() {
	}

	public static void run(Options options) throws IOException {
		Mappings mappings = Mappings.read(options.path("mojang"), options.path("tsrg"), options.path("intermediary"));
		Game game = Game.join(JarClass.read(options.path("obf")), mappings);
		NameTable table = NameTable.of(game);
		Names names = Names.parse(table.text());
		Lookups.check(game, names, table.severalNames());
		if (options.has("renamed")) Proof.check(game, names, options.paths("renamed"));
		Path out = options.path("out").toAbsolutePath();
		Files.createDirectories(out.getParent());
		byte[] text = table.text().getBytes(StandardCharsets.UTF_8);
		Files.write(out, text);
		System.out.printf("%d classes, %d members, %d by owner, %d SRG names with several names; %d bytes%s%n", table.classes(),
				table.members(), table.byOwner(), table.severalNames().size(), text.length,
				options.has("renamed") ? "; as in the renamed game" : "; not compared with a renamed game");
	}
}
