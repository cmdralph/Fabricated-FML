package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

class LoaderBridgeTest {
	/** Defines packages as Knot does, which gives its class loader this method. */
	private static final class Knot extends ClassLoader {
		@SuppressWarnings("unused")
		public Package definePackageFwd(String name, String specTitle, String specVersion, String specVendor, String implTitle,
				String implVersion, String implVendor, URL sealBase) {
			return definePackage(name, specTitle, specVersion, specVendor, implTitle, implVersion, implVendor, sealBase);
		}
	}

	@Test
	void aPackageGetsItsVersionUnlessItIsThere() throws ReflectiveOperationException {
		Knot knot = new Knot();
		LoaderBridge.definePackages(knot, List.of("a.b"), "1");
		LoaderBridge.definePackages(knot, List.of("a.b", "a.c"), "2");
		assertEquals("1", knot.getDefinedPackage("a.b").getImplementationVersion());
		assertEquals("2", knot.getDefinedPackage("a.c").getImplementationVersion());
		assertThrows(NoSuchMethodException.class, () -> LoaderBridge.definePackages(getClass().getClassLoader(), List.of("a.b"), "1"));
	}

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
