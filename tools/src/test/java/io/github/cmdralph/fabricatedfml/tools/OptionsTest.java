package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class OptionsTest {
	@Test
	void readsNamedValues() {
		Options options = Options.parse(List.of("--vanilla", "a.jar,b.jar"), Set.of("vanilla", "out"));
		assertEquals(List.of(Path.of("a.jar"), Path.of("b.jar")), options.paths("vanilla"));
		assertThrows(IllegalArgumentException.class, () -> options.path("out"));
	}

	@Test
	void rejectsWrongArguments() {
		assertThrows(IllegalArgumentException.class, () -> Options.parse(List.of("--other", "x"), Set.of("out")));
		assertThrows(IllegalArgumentException.class, () -> Options.parse(List.of("--out"), Set.of("out")));
		assertThrows(IllegalArgumentException.class, () -> Options.parse(List.of("--out", "a", "--out", "b"), Set.of("out")));
		assertThrows(IllegalArgumentException.class, () -> Main.main(new String[0]));
		assertThrows(IllegalArgumentException.class, () -> Main.main(new String[] {"unknown"}));
	}
}
