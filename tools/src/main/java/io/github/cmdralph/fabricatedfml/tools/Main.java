package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.tools.games.GamesCommand;
import io.github.cmdralph.fabricatedfml.tools.names.NamesCommand;
import io.github.cmdralph.fabricatedfml.tools.patches.Hooks;
import io.github.cmdralph.fabricatedfml.tools.patches.Members;
import io.github.cmdralph.fabricatedfml.tools.seams.HookseamsCommand;
import io.github.cmdralph.fabricatedfml.tools.seams.OwnSeamsCommand;
import io.github.cmdralph.fabricatedfml.tools.seams.SeamsCommand;

/**
 * The build's programs: {@code coverage}, {@code tweaks}, {@code members}, {@code hooks}, {@code hookseams}, {@code seams},
 * {@code names} and {@code games}. */
public final class Main {
	private static final String USAGE = """
			coverage --vanilla <jar,...> --patched <jar> --out <json> [--markdown <md>] [--patches <dir>]
			tweaks   --vanilla <jar,...> <platform> --out <class tweaker> [--notes <txt>]
			members  --vanilla <jar,...> --server <server classes jar> <platform> \
			--patches <dir> --minecraft <version> [--rules <file>] --out <dir> [--by-hand <txt>]
			hooks    --vanilla <jar,...> --server <server classes jar> <platform> \
			--patches <dir> --members <members.json> --minecraft <version> [--rules <file>] --out <dir>
			  where <platform> is --patched <jar> --neoforge <universal jar> (tweaks needs no --patched), or for Forge
			  --patched <patched.jar of games> --forge <jar,...> --names <table>
			hookseams --vanilla <jar,...> --patched <jar> --platform <jar,...> --listing <listing.json> \
			[--config <platform.json>] --out <hooks.json> [--needs <needs.json>] [--mods <jar,...> --report <txt>]
			  for Forge, hookseams, ownseams and seams also take --kind forge --names <table>
			ownseams --vanilla <jar,...> --patched <jar> --platform <jar,...> --listing <listing.json> --hooks <hooks.json> \
			--ours <folder,...> --seams <seams.json> --out <json>
			seams    --vanilla <jar,...> --patched <jar> --platform <jar,...> [--ours <jar>] [--listing <listing.json>] \
			[--mods <jar,...>] [--dependencies <jar,...>] [--config <platform.json>] --out <json> [--markdown <md>]
			names    --tsrg <joined.tsrg> --mojang <client mappings> --intermediary <jar> --obf <client jar> --server <server classes jar> \
			[--patched <installer's patched jar>] [--renamed <jar,...>] --out <file>
			games    --loader <jar,...> --intermediary <jar> --client <jar> --server <server classes jar> --out <dir>
			games    --names <table> --srg <jar> --patched <jar> --forge <jar,...> --patches <dir> --libraries <jar,...> --out <dir>""";

	private Main() {
	}

	public static void main(String[] args) throws IOException, MetadataException {
		if (args.length == 0) throw new IllegalArgumentException("No program given:\n" + USAGE);
		List<String> rest = Arrays.asList(args).subList(1, args.length);
		switch (args[0]) {
			case "coverage" -> Coverage.run(Options.parse(rest, Set.of("vanilla", "patched", "out", "markdown", "patches")));
			case "tweaks" -> PlatformTweaks.run(Options.parse(rest, Set.of("vanilla", "patched", "neoforge", "forge", "names", "out", "notes")));
			case "members" -> Members.run(Options.parse(rest,
					Set.of("vanilla", "server", "patched", "neoforge", "forge", "names", "patches", "minecraft", "rules", "out", "by-hand")));
			case "hooks" -> Hooks.run(Options.parse(rest,
					Set.of("vanilla", "server", "patched", "neoforge", "forge", "names", "patches", "members", "minecraft", "rules", "out")));
			case "hookseams" -> HookseamsCommand.run(Options.parse(rest,
					Set.of("kind", "names", "vanilla", "patched", "platform", "listing", "config", "out", "needs", "mods", "report")));
			case "ownseams" -> OwnSeamsCommand.run(Options.parse(rest,
					Set.of("kind", "names", "vanilla", "patched", "platform", "listing", "hooks", "ours", "seams", "out")));
			case "seams" -> SeamsCommand.run(Options.parse(rest,
					Set.of("kind", "names", "vanilla", "patched", "platform", "ours", "listing", "mods", "dependencies", "config", "out", "markdown")));
			case "names" -> NamesCommand.run(Options.parse(rest, Set.of("tsrg", "mojang", "intermediary", "obf", "server", "patched", "renamed", "out")));
			case "games" -> GamesCommand.run(Options.parse(rest, Set.of("loader", "intermediary", "client", "server", "names", "srg", "patched", "forge", "patches", "libraries", "out")));
			default -> throw new IllegalArgumentException("Unknown program " + args[0] + ":\n" + USAGE);
		}
	}
}
