package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.launch.FabricMixinBootstrap;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.metadata.ModMetadataParser;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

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

	/** Mixin runs a mod by its rules of before 0.10.0 where the mod accepts a Fabric Loader older than 0.12. */
	@Test
	void theLoaderAModAcceptsSaysWhichRulesItsMixinsGoBy(@TempDir Path config) throws Exception {
		for (String old : List.of("{}", "\"depends\": {\"minecraft\": \"*\"}", "\"depends\": {\"fabricloader\": \"*\"}",
				"\"depends\": {\"fabricloader\": \">=0.11.7\"}", "\"depends\": {\"fabricloader\": \"<0.19\"}",
				"\"depends\": {\"fabricloader\": [\">=0.16\", \"0.11.x\"]}", "\"recommends\": {\"fabricloader\": \">=0.19\"}")) {
			assertTrue(isOldMixin(metadata(old, config)), old);
		}
		for (String current : List.of("\"depends\": {\"fabricloader\": \">=0.12\"}", "\"depends\": {\"fabric-loader\": \">=0.19.5\"}",
				"\"breaks\": {\"fabricloader\": \"<0.14\"}", "\"depends\": {\"fabricloader\": \">=0.11\"}, \"breaks\": {\"fabricloader\": \"<0.15\"}")) {
			assertFalse(isOldMixin(metadata(current, config)), current);
		}
		Files.writeString(config.resolve("fabric_loader_dependencies.json"),
				"{\"version\": 1, \"overrides\": {\"mod\": {\"depends\": {\"fabricloader\": \"*\"}}}}");
		assertTrue(isOldMixin(metadata("\"depends\": {\"fabricloader\": \">=0.19\"}", config)), "as overridden");
	}

	/** What we say, once Loader's own working out says the same. */
	private static boolean isOldMixin(LoaderModMetadata metadata) throws Exception {
		Method create = ModCandidateImpl.class.getDeclaredMethod("createPlain", List.class, LoaderModMetadata.class, boolean.class, Collection.class);
		create.setAccessible(true);
		ModContainerImpl mod = new ModContainerImpl((ModCandidateImpl) create.invoke(null, List.of(Path.of("m.jar")), metadata, false, List.of()));
		Method loaders = Class.forName(FabricMixinBootstrap.class.getName() + "$MixinConfigDecorator").getDeclaredMethod("getMixinCompat",
				ModContainerImpl.class);
		loaders.setAccessible(true);
		boolean old = LoaderBridge.isOldMixin(metadata);
		// FabricUtil.COMPATIBILITY_0_10_0 is where Mixin's rules for variables changed.
		assertEquals((int) loaders.invoke(null, mod) < 10000, old, "as Fabric Loader works it out");
		return old;
	}

	private static LoaderModMetadata metadata(String relations, Path config) throws Exception {
		String json = "{\"schemaVersion\": 1, \"id\": \"mod\", \"version\": \"1\"" + (relations.equals("{}") ? "" : ", " + relations) + "}";
		return ModMetadataParser.parseMetadata(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), "m.jar", List.of(),
				new VersionOverrides(), new DependencyOverrides(config), false);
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
