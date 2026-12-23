package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.List;
import java.util.Map;

/** A platform named so that nothing in shared code can know it. */
final class TestPlatform {
	static final String METADATA = "META-INF/test.mods.toml";
	static final Platform PLATFORM = new Platform("testplatform", "Test Platform", "5.0", "99.1", "official", METADATA, Map.of("javafml", "3"),
			Map.of("0.17.1", "0.19.0", "0.17.5", "0.20.0"), "0.17.1", List.of("Lapi/Mod;"), List.of("Lapi/Hook;"), List.of("game/"),
			List.of("game/client/"), List.of("lib:supplied"), Map.of("META-INF/services/api.Processor", "it changes classes itself"), "api.Language", "api/Base",
			"api/Jar.version(Ljava/lang/Class;)Ljava/util/Optional;",
			Map.of("java/lang/ModuleLayer.findModule(Ljava/lang/String;)Ljava/util/Optional;", "ours/Layers.findModule"),
			Map.of("api/Loader", "ours/Loaders.is"));

	private TestPlatform() {
	}

	/** What a launch of one build shares, on one side. */
	static KeyParts parts(boolean client) {
		return new KeyParts("build 1", "99.1", "0.20.0", "1.0", "5.0", "mixin 1", "libraries 1", 25, client, "{}");
	}

	static String toml(String id, String more) {
		return "license = \"MIT\"\n" + more + "\n[[mods]]\nmodId = \"" + id + "\"\nversion = \"1.0\"\n";
	}
}
