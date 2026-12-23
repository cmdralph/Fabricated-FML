package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.tools.seams.HookseamsCommand;
import io.github.cmdralph.fabricatedfml.tools.seams.SeamsCommand;

/** The build's programs: {@code coverage}, {@code tweaks}, {@code members}, {@code hookseams} and {@code seams}. */
public final class Main {
	private static final String USAGE = """
			coverage --vanilla <jar,...> --patched <jar> --out <json> [--markdown <md>] [--patches <dir>]
			tweaks   --vanilla <jar,...> --neoforge <universal jar> --out <class tweaker> [--notes <txt>]
			members  --vanilla <jar,...> --server <server classes jar> --patched <jar> --neoforge <universal jar> \
			--patches <dir> --out <dir> [--by-hand <txt>]
			hookseams --vanilla <jar,...> --patched <jar> --platform <jar,...> --listing <listing.json> \
			[--config <platform.json>] --out <hooks.json> [--mods <jar,...> --report <txt>]
			seams    --vanilla <jar,...> --patched <jar> --platform <jar,...> [--ours <jar>] [--listing <listing.json>] \
			[--mods <jar,...>] [--dependencies <jar,...>] [--config <platform.json>] --out <json> [--markdown <md>]""";

	private Main() {
	}

	public static void main(String[] args) throws IOException, MetadataException {
		if (args.length == 0) throw new IllegalArgumentException("No program given:\n" + USAGE);
		List<String> rest = Arrays.asList(args).subList(1, args.length);
		switch (args[0]) {
			case "coverage" -> Coverage.run(Options.parse(rest, Set.of("vanilla", "patched", "out", "markdown", "patches")));
			case "tweaks" -> PlatformTweaks.run(Options.parse(rest, Set.of("vanilla", "neoforge", "out", "notes")));
			case "members" -> AddedMembers.run(Options.parse(rest, Set.of("vanilla", "server", "patched", "neoforge", "patches", "out", "by-hand")));
			case "hookseams" -> HookseamsCommand.run(Options.parse(rest,
					Set.of("vanilla", "patched", "platform", "listing", "config", "out", "mods", "report")));
			case "seams" -> SeamsCommand.run(Options.parse(rest,
					Set.of("vanilla", "patched", "platform", "ours", "listing", "mods", "dependencies", "config", "out", "markdown")));
			default -> throw new IllegalArgumentException("Unknown program " + args[0] + ":\n" + USAGE);
		}
	}
}
