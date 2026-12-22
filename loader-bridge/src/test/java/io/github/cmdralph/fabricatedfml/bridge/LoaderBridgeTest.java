package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class LoaderBridgeTest {
	@Test
	void findsTheJarAClassComesFrom() {
		Path jar = LoaderBridge.jarOf(Test.class.getName(), getClass().getClassLoader());
		assertTrue(Files.isRegularFile(jar) && jar.toString().endsWith(".jar"), jar.toString());
	}

	@Test
	void aClassThatIsNowhereIsAFault() {
		assertThrows(IllegalStateException.class, () -> LoaderBridge.jarOf("no.such.Type", getClass().getClassLoader()));
	}
}
