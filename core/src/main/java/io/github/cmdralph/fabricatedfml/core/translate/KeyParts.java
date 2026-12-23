package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.Arrays;

import io.github.cmdralph.fabricatedfml.core.json.Json;

/**
 * What is the same for all mods of a launch and can change what a translation finds: the part of the cache key that no
 * mod's jar holds. Every component must be in {@link #text}.
 *
 * @param build       the hash of our own jar, which holds the seams, the tables and what describes the platform
 * @param loader      Fabric Loader's version
 * @param platformApi the platform's version
 * @param mixin       the hash of the jar Mixin comes from: its version constant would be compiled into ours
 * @param libraries   the hash of the game's other libraries, which the launcher chooses
 * @param java        the feature version of the running Java, whose classes the checks read
 * @param config      {@code Config.fingerprint}: the settings that change a translation
 * @param game        the hash of what else makes the game the mods are checked against: its jars, what Loader patched in it
 *                    and the methods that stay as they are; empty where that isn't known yet
 */
public record KeyParts(String build, String minecraft, String loader, String fabricApi, String platformApi, String mixin, String libraries, int java,
		boolean client, String config, String game) {
	public KeyParts(String build, String minecraft, String loader, String fabricApi, String platformApi, String mixin, String libraries, int java,
			boolean client, String config) {
		this(build, minecraft, loader, fabricApi, platformApi, mixin, libraries, java, client, config, "");
	}

	public KeyParts withGame(String game) {
		return new KeyParts(build, minecraft, loader, fabricApi, platformApi, mixin, libraries, java, client, config, game);
	}

	/** All of them as one text that no two sets of parts share. */
	public String text() {
		return Json.write(Arrays.asList(build, minecraft, loader, fabricApi, platformApi, mixin, libraries, java, client, config, game), false);
	}
}
