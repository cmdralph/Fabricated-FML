package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.translate.Discovery;

class LanguageWiringTest {
	private static Discovery.Language language(String name, String jar, String packageVersion) {
		return new Discovery.Language(name, "2", name + ".Loader", Path.of(jar), jar, packageVersion, List.of(name));
	}

	@Test
	void whatIsRedirectedGoesBeforeAllJarsAndTheRuntimeLibraryGetsTheLanguages() throws ReflectiveOperationException {
		List<String> defined = new ArrayList<>();
		Map<Path, Path> overlays = Map.of(Path.of("klf.jar"), Path.of("klf-overlay.jar"));
		List<Discovery.Language> chosen = List.of(language("java", "java.jar", null), language("klf", "klf.jar", "2"));
		LanguageWiring wiring = LanguageWiring.of(chosen, overlays::get, List.of(new Discovery.Library(Path.of("java.jar"), null, true),
				new Discovery.Library(Path.of("klf.jar"), null, true), new Discovery.Library(Path.of("stdlib.jar"), null, true)));
		LanguageWiring.define(chosen, (packages, version) -> defined.add(packages + " " + version));
		assertEquals(List.of(Path.of("klf-overlay.jar"), Path.of("java.jar"), Path.of("klf.jar"), Path.of("stdlib.jar")), wiring.classPath());
		assertEquals(List.of(new LaunchState.Language("java", "2", "java.Loader"), new LaunchState.Language("klf", "2", "klf.Loader")), wiring.languages());
		assertEquals(List.of("[klf] 2"), defined);
	}
}
