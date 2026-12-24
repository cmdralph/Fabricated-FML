package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * What a generator reads of a platform, from its options. {@code --neoforge} names NeoForge's jar. {@code --forge} names
 * Forge's jars, with the names of the game, and needs the table of names ({@code --names}) and the pairs of the lambdas
 * ({@code --lambdas}) that are made with its patched game.
 *
 * @param patched  the patched game's files
 * @param platform the files of the platform's jars
 */
public record PlatformInputs(PlatformKind kind, Map<String, byte[]> patched, Map<String, byte[]> platform) {
	/** @param vanilla the game's files */
	public static PlatformInputs read(Options options, Map<String, byte[]> vanilla) throws IOException {
		if (options.has("neoforge") == options.has("forge")) {
			throw new IllegalArgumentException("Give --neoforge for a NeoForge version or --forge for a Forge one");
		}
		Map<String, byte[]> patched = Jars.read(List.of(options.path("patched")));
		if (options.has("neoforge")) return new PlatformInputs(PlatformKind.NEOFORGE, patched, Jars.read(List.of(options.path("neoforge"))));
		SrgNames names = SrgNames.parse(Files.readString(options.path("names"), StandardCharsets.UTF_8));
		Map<String, byte[]> prepared = ForgeGame.prepare(vanilla, patched, names,
				Files.readString(options.path("lambdas"), StandardCharsets.UTF_8));
		if (options.has("patches")) ForgeGame.checkPatches(options.path("patches"), prepared, names);
		return new PlatformInputs(PlatformKind.forge(names), prepared, Jars.read(options.paths("forge")));
	}
}
