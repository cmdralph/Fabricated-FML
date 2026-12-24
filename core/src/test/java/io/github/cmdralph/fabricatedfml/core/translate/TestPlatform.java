package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;

/** A platform named so that nothing in shared code can know it. */
final class TestPlatform {
	static final String METADATA = "META-INF/test.mods.toml";
	static final Platform PLATFORM = new Platform("testplatform", "Test Platform", "5.0", "99.1", "official", METADATA, Map.of("javafml", "3"),
			Map.of("0.17.1", "0.19.0", "0.17.5", "0.20.0"), "0.17.1", List.of("Lapi/Mod;"), List.of("Lapi/Hook;"), List.of("game/"),
			List.of("game/client/"), List.of("lib:supplied"), Map.of("META-INF/services/api.Processor", "it changes classes itself"), "api.Language", "api/Base",
			"api/Jar.version(Ljava/lang/Class;)Ljava/util/Optional;",
			Map.of("java/lang/ModuleLayer.findModule(Ljava/lang/String;)Ljava/util/Optional;", "ours/Layers.findModule"),
			Map.of("api/Loader", "ours/Loaders.is"));

	/** The same in Forge's dialect, where a jar's mixins and a language's version come from its manifest. */
	static final Platform FORGE = new Platform("testforge", "Test Forge", "47.4", "20.1", "intermediary", "META-INF/mods.toml",
			Map.of("javafml", "47"), Map.of("0.9.2", "0.11.0"), "0.9.2", List.of("Lapi/Mod;"), List.of("Lapi/Hook;"), List.of("game/"),
			List.of("game/client/"), List.of("lib:supplied"), Map.of("META-INF/coremods.json", "it changes classes itself"), "api.Language", "",
			"api/Jar.version(Ljava/lang/Class;)Ljava/util/Optional;", Map.of(), Map.of(), Dialect.FORGE, Map.of("mod.testforge", List.of("47.1")),
			"", Set.of(), Set.of());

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
