package io.github.cmdralph.fabricatedfml.tools.api;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The command line.
 *
 * @param platformName {@code neoforge} or {@code forge}, as the report says
 * @param libraries folders, searched for jars at any depth, and single jars; where two hold a class, the first given wins
 * @param forge     what brings the game and Forge's published jars to the same names; {@code null} where they have them
 * @param own       what the names of our own classes start with, whose references are listed apart; {@code null} without
 * @param tweaks    {@code null} where the option is left out, as for {@code additions}, {@code shapes} and {@code markdown}
 */
record Options(String platformName, List<Path> game, List<Path> libraries, Path api, List<Path> platform, Forge forge, String own, Path tweaks,
		Path additions, Path shapes, Path out, Path markdown) {
	static final String USAGE = """
			ApiCheck neoforge|forge|forge-renamed --game <jar,...> --libraries <folder or jar,...> --api <jar> --platform <jar,...>
			    [--tweaks <class tweaker>] [--additions <json>] [--shapes <json>] [--own <start of our class names>]
			    --out <json> [--markdown <file>]
			forge, where the game is obfuscated and Forge's jars are as published, also needs:
			    --obf-to-srg <tsrg> --class-names <Mojang mappings> --intermediary <jar>
			forge-renamed is for a game and jars that already have the same names, as the build writes them.
			Where two libraries hold a class, the first given wins: list the game's own before a folder that has others.""";

	/** What brings an obfuscated 1.20.1 and Forge's published jars to the same names. */
	record Forge(Path obfToSrg, Path classNames, Path intermediary) {
	}

	private static final Set<String> KINDS = Set.of("neoforge", "forge", "forge-renamed");
	private static final Set<String> COMMON = Set.of("--game", "--libraries", "--api", "--platform", "--tweaks", "--additions",
			"--shapes", "--own", "--out", "--markdown");
	private static final Set<String> FORGE = Set.of("--obf-to-srg", "--class-names", "--intermediary");

	static Options parse(String... args) throws InputException {
		if (args.length == 0 || !KINDS.contains(args[0])) throw new InputException("Say neoforge or forge first.\n" + USAGE);
		boolean forge = args[0].equals("forge");
		Map<String, String> values = new LinkedHashMap<>();
		for (int i = 1; i < args.length; i += 2) {
			String name = args[i];
			if (!COMMON.contains(name) && !(forge && FORGE.contains(name))) throw new InputException("Unknown option " + name + "\n" + USAGE);
			if (i + 1 == args.length || args[i + 1].startsWith("--")) throw new InputException(name + " needs a value");
			if (values.put(name, args[i + 1]) != null) throw new InputException(name + " is given twice");
		}
		Forge mappings = forge
				? new Forge(required(values, "--obf-to-srg"), required(values, "--class-names"), required(values, "--intermediary"))
				: null;
		return new Options(args[0].equals("neoforge") ? "neoforge" : "forge", list(values, "--game"), list(values, "--libraries"), required(values, "--api"), list(values, "--platform"),
				mappings, values.get("--own"), optional(values, "--tweaks"), optional(values, "--additions"), optional(values, "--shapes"),
				required(values, "--out"), optional(values, "--markdown"));
	}

	private static Path optional(Map<String, String> values, String name) {
		String value = values.get(name);
		return value == null ? null : Path.of(value);
	}

	private static Path required(Map<String, String> values, String name) throws InputException {
		if (!values.containsKey(name)) throw new InputException(name + " is missing\n" + USAGE);
		return optional(values, name);
	}

	private static List<Path> list(Map<String, String> values, String name) throws InputException {
		required(values, name);
		List<Path> paths = new ArrayList<>();
		for (String each : values.get(name).split(",")) {
			if (!each.isBlank()) paths.add(Path.of(each.strip()));
		}
		if (paths.isEmpty()) throw new InputException(name + " names no file");
		return paths;
	}
}
