package io.github.cmdralph.fabricatedfml.tools;

import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;

/**
 * What differs between the platforms by name, and in how their patched game comes.
 *
 * @param code           the package of the platform's own classes, as the start of an internal name
 * @param namespace      the class tweaker's, which is that of the names the game runs with
 * @param metadata       the file of the platform's jar that lists its access transformers, or null
 * @param transformer    the access transformer the platform's jar has without listing it, or null
 * @param interfaces     the file of the platform's jar that lists the interfaces it adds to the game's classes, or null
 *                       where they are read off the patched classes
 * @param sources        what the patches call the game's classes and members
 * @param namedVariables whether the two games call their local variables the same, so that the names tell them apart
 * @param pairedLambdas  whether a lambda of the patched game that has the name of one of the game's is that one, and no
 *                       other stands for it
 * @param changedAhead   whether what the platform changes when it launches is in the patched game already, so that the
 *                       methods that ask a getter in place of a field are read off the two games
 */
public record PlatformKind(String code, String namespace, String metadata, String transformer, String interfaces, SourceNames sources,
		boolean namedVariables, boolean pairedLambdas, boolean changedAhead) {
	/** The package of Forge's own classes. */
	public static final String FORGE_CODE = "net/minecraftforge/";
	/** NeoForge, whose patches and game have the names that Minecraft 26 ships. */
	public static final PlatformKind NEOFORGE = new PlatformKind("net/neoforged/", "official", ModsTomlParser.NEOFORGE_PATH, null,
			PlatformTweaks.INTERFACES, SourceNames.SAME, true, false, false);

	/**
	 * Forge 47, whose game is compared in Intermediary names, the patched one recompiled from decompiled source.
	 *
	 * @param sources the table of names, read backwards
	 */
	public static PlatformKind forge(SourceNames sources) {
		return new PlatformKind(FORGE_CODE, "intermediary", null, "META-INF/accesstransformer.cfg", null, sources, false, true, true);
	}
}
