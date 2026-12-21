package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** The build's programs: {@code coverage} and {@code tweaks}. */
public final class Main {
	private static final String USAGE = """
			coverage --vanilla <jar,...> --patched <jar> --out <json> [--markdown <md>] [--patches <dir>]
			tweaks   --vanilla <jar,...> --neoforge <universal jar> --out <class tweaker> [--notes <txt>]""";

	private Main() {
	}

	public static void main(String[] args) throws IOException, MetadataException {
		if (args.length == 0) throw new IllegalArgumentException("No program given:\n" + USAGE);
		List<String> rest = Arrays.asList(args).subList(1, args.length);
		switch (args[0]) {
			case "coverage" -> Coverage.run(Options.parse(rest, Set.of("vanilla", "patched", "out", "markdown", "patches")));
			case "tweaks" -> PlatformTweaks.run(Options.parse(rest, Set.of("vanilla", "neoforge", "out", "notes")));
			default -> throw new IllegalArgumentException("Unknown program " + args[0] + ":\n" + USAGE);
		}
	}
}
