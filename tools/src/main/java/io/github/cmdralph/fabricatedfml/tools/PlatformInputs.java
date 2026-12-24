package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * What a generator reads of a platform, from its options. {@code --neoforge} names NeoForge's jar. {@code --forge} names
 * Forge's jars, with the names of the game, and needs the table of names ({@code --names}); its {@code --patched} is the
 * {@code patched.jar} that {@code games} writes, which has one set of names.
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
		checkPrepared(vanilla, patched, names);
		if (options.has("patches")) ForgeGame.checkPatches(options.path("patches"), patched, names);
		return new PlatformInputs(PlatformKind.forge(names), patched, Jars.read(options.paths("forge")));
	}

	/**
	 * Fails for a patched jar that {@code games} did not write, such as the installer's: a class that patches add there may
	 * still have Mojang's name for the class around it, and the generators would take it for another.
	 */
	private static void checkPrepared(Map<String, byte[]> vanilla, Map<String, byte[]> patched, SrgNames names) throws IOException {
		for (String path : patched.keySet()) {
			if (!path.endsWith(".class") || vanilla.containsKey(path)) continue;
			String name = path.substring(0, path.length() - ".class".length());
			if (!names.game(name).equals(name)) {
				throw new IOException("The class " + name + " of --patched has Mojang's name: give the patched.jar that games writes");
			}
		}
	}
}
