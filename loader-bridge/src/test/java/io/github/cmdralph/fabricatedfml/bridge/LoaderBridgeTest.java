package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.ClosedFileSystemException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinLevel;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.launch.FabricMixinBootstrap;
import net.fabricmc.loader.impl.launch.FabricMixinVersions;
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

	/** Mixin runs a mod by the rules of the Mixin that came with the lowest Loader the mod accepts. */
	@Test
	void theLoaderAModAcceptsSaysWhichRulesItsMixinsGoBy(@TempDir Path config) throws Exception {
		Map<String, Integer> levels = new LinkedHashMap<>();
		for (String oldest : List.of("{}", "\"depends\": {\"minecraft\": \"*\"}", "\"depends\": {\"fabricloader\": \"*\"}",
				"\"depends\": {\"fabricloader\": \">=0.11.7\"}", "\"depends\": {\"fabricloader\": \"<0.19\"}",
				"\"depends\": {\"fabricloader\": [\">=0.16\", \"0.11.x\"]}", "\"recommends\": {\"fabricloader\": \">=0.19\"}")) {
			levels.put(oldest, 9002);
		}
		levels.put("\"depends\": {\"fabricloader\": \">=0.12\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.11\"}, \"breaks\": {\"fabricloader\": \"<0.15\"}", 10000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.16\"}", 14000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.17.2\"}", 14000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.17.3\"}", 16005);
		levels.put("\"depends\": {\"fabricloader\": \">=0.18.4\"}", 17000);
		levels.put("\"depends\": {\"fabricloader\": \">=0.19.0-beta\"}", 17000);
		levels.put("\"depends\": {\"fabricloader\": \">0.19.0\"}", 17001);
		levels.put("\"depends\": {\"fabric-loader\": \">=0.19.5\"}", 17004);
		levels.put("\"depends\": {\"fabricloader\": \">=0.20\"}", 17005);
		levels.put("\"breaks\": {\"fabricloader\": \"<0.18.4\"}", 17000);
		for (Map.Entry<String, Integer> expected : levels.entrySet()) {
			assertEquals(expected.getValue(), mixinLevel(metadata(expected.getKey(), config)), expected.getKey());
		}
		Files.writeString(config.resolve("fabric_loader_dependencies.json"),
				"{\"version\": 1, \"overrides\": {\"mod\": {\"depends\": {\"fabricloader\": \"*\"}}}}");
		assertEquals(9002, mixinLevel(metadata("\"depends\": {\"fabricloader\": \">=0.19\"}", config)), "as overridden");
	}

	/** The build has no Loader to ask, so it goes by these. */
	@Test
	void theLevelsAreThoseOfFabricLoader() {
		for (MixinLevel.Since since : MixinLevel.LOADERS) {
			assertEquals(since.loader(), FabricMixinVersions.getMinLoaderVersion(since.level()), "level " + since.level());
		}
	}

	/** What we say, once Loader's own working out says the same. */
	private static int mixinLevel(LoaderModMetadata metadata) throws Exception {
		Method create = ModCandidateImpl.class.getDeclaredMethod("createPlain", List.class, LoaderModMetadata.class, boolean.class, Collection.class);
		create.setAccessible(true);
		ModContainerImpl mod = new ModContainerImpl((ModCandidateImpl) create.invoke(null, List.of(Path.of("m.jar")), metadata, false, List.of()));
		Method loaders = Class.forName(FabricMixinBootstrap.class.getName() + "$MixinConfigDecorator").getDeclaredMethod("getMixinCompat",
				ModContainerImpl.class);
		loaders.setAccessible(true);
		int level = LoaderBridge.mixinLevel(metadata);
		assertEquals(loaders.invoke(null, mod), level, "as Fabric Loader works it out");
		return level;
	}

	private static LoaderModMetadata metadata(String relations, Path config) throws Exception {
		String json = "{\"schemaVersion\": 1, \"id\": \"mod\", \"version\": \"1\"" + (relations.equals("{}") ? "" : ", " + relations) + "}";
		return ModMetadataParser.parseMetadata(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), "m.jar", List.of(),
				new VersionOverrides(), new DependencyOverrides(config), false);
	}

	/**
	 * Mixin asks the class loader for a mod's config, so from a multi-release jar it gets the copy for its version of Java,
	 * while Loader reads the plain one.
	 */
	@Test
	void aModsFileIsComparedInTheCopyThatJavaGives(@TempDir Path folder) throws Exception {
		byte[] plain = {1};
		byte[] newer = {2};
		Map<String, byte[]> entries = new LinkedHashMap<>();
		entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMulti-Release: true\r\n\r\n".getBytes(StandardCharsets.UTF_8));
		entries.put("mod.mixins.json", plain);
		entries.put("META-INF/versions/17/mod.mixins.json", newer);
		entries.put("META-INF/versions/17/newer.mixins.json", newer);
		entries.put("META-INF/versions/99/later.mixins.json", newer);
		entries.put("same.mixins.json", plain);
		Installed mod = installed(jarWith(folder.resolve("versions.jar"), entries), folder);
		assertArrayEquals(plain, mod.files().apply("mod.mixins.json"), "as Loader reads it");

		Launch launch = new Launch(null);
		launch.fabric = List.of(mod);
		assertArrayEquals(newer, launch.modFile("mod.mixins.json", List.of(), null));
		assertArrayEquals(newer, mod.onClassPath().apply("newer.mixins.json"), "a file only that version has");
		assertArrayEquals(plain, mod.onClassPath().apply("same.mixins.json"));
		assertNull(mod.onClassPath().apply("later.mixins.json"), "for a version of Java to come");
		assertNull(mod.onClassPath().apply("none.mixins.json"));

		// Without the manifest's word, Java gives the plain copy.
		entries.remove("META-INF/MANIFEST.MF");
		assertArrayEquals(plain, installed(jarWith(folder.resolve("plain.jar"), entries), folder).onClassPath().apply("mod.mixins.json"));
		// A jar that isn't taken apart here goes by what Loader reads.
		entries.put("META-INF/versions/17/com\\", plain);
		assertArrayEquals(plain, installed(jarWith(folder.resolve("odd.jar"), entries), folder).onClassPath().apply("mod.mixins.json"));
	}

	/** Each name the checks ask for is asked of every Fabric mod, and opening a large jar takes milliseconds. */
	@Test
	void aModsJarIsOpenedOnlyForTheFilesJavaTakesAnotherCopyOf(@TempDir Path folder) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMulti-Release: true\r\n\r\n".getBytes(StandardCharsets.UTF_8));
		entries.put("mod.mixins.json", new byte[] {1});
		entries.put("META-INF/versions/17/mod.mixins.json", new byte[] {2});
		entries.put("same.mixins.json", new byte[] {3});
		LoaderBridge bridge = new LoaderBridge();
		AtomicInteger opened = new AtomicInteger();
		LoaderBridge.Opening open = bridge.opening;
		bridge.opening = jar -> {
			opened.incrementAndGet();
			return open.open(jar);
		};
		Installed mod = installed(bridge, jarWith(folder.resolve("versions.jar"), entries), folder);
		assertEquals(0, opened.get(), "not before something is asked for");
		for (int asked = 0; asked < 3; asked++) {
			assertArrayEquals(new byte[] {3}, mod.onClassPath().apply("same.mixins.json"));
			assertNull(mod.onClassPath().apply("lib.mixins.json"));
		}
		assertEquals(1, opened.get(), "once, to see which files have other copies");
		assertArrayEquals(new byte[] {2}, mod.onClassPath().apply("mod.mixins.json"));
		assertEquals(2, opened.get());

		entries.remove("META-INF/MANIFEST.MF");
		opened.set(0);
		Installed plain = installed(bridge, jarWith(folder.resolve("plain.jar"), entries), folder);
		for (int asked = 0; asked < 3; asked++) assertArrayEquals(new byte[] {1}, plain.onClassPath().apply("mod.mixins.json"));
		assertEquals(1, opened.get(), "a jar whose manifest doesn't speak of versions has none");
	}

	private static Installed installed(Path jar, Path config) throws Exception {
		return installed(new LoaderBridge(), jar, config);
	}

	private static Installed installed(LoaderBridge bridge, Path jar, Path config) throws Exception {
		Method create = ModCandidateImpl.class.getDeclaredMethod("createPlain", List.class, LoaderModMetadata.class, boolean.class, Collection.class);
		create.setAccessible(true);
		ModContainerImpl mod = new ModContainerImpl((ModCandidateImpl) create.invoke(null, List.of(jar), metadata("{}", config), false, List.of()));
		return bridge.installed(mod, EnvType.CLIENT);
	}

	private static Path jarWith(Path jar, Map<String, byte[]> entries) throws IOException {
		try (OutputStream file = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(file)) {
			for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
			}
		}
		return jar;
	}

	/** Whether a class is there is seen without reading it, and is yes only where reading gives one. */
	@Test
	void aSourceSaysThatItHasAClassOnlyWhereItCanBeRead(@TempDir Path folder) throws IOException {
		Path root = Files.createDirectory(folder.resolve("game"));
		Files.write(root.resolve("There.class"), new byte[] {1});
		Files.createDirectory(root.resolve("Folder.class"));
		ClassBytesSource source = LoaderBridge.roots(List.of(folder.resolve("none"), root));
		assertTrue(source.contains("There"));
		for (String gone : List.of("Gone", "Folder", "nul\0name")) {
			assertFalse(source.contains(gone), gone);
			assertNull(source.read(gone), gone);
		}
		Path jar = jarWith(folder.resolve("game.jar"), "There.class", new byte[] {1});
		FileSystem zip = FileSystems.newFileSystem(jar);
		ClassBytesSource inJar = LoaderBridge.roots(List.of(zip.getPath("/")));
		assertTrue(inJar.contains("There"));
		zip.close();
		assertThrows(ClosedFileSystemException.class, () -> inJar.read("There"));
		assertThrows(ClosedFileSystemException.class, () -> inJar.contains("There"));
	}

	@Test
	void aClassThatMayNotBeReadIsThereAndCantBeRead(@TempDir Path root) throws IOException {
		assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
		Path file = Files.write(root.resolve("There.class"), new byte[] {1});
		Files.setPosixFilePermissions(file, Set.of());
		assumeTrue(!Files.isReadable(file), "not as a user who may read anything");
		ClassBytesSource classes = LoaderBridge.roots(List.of(root)).memoised();
		assertTrue(classes.contains("There"));
		assertThrows(AccessDeniedException.class, () -> classes.read("There"));
	}

	@Test
	void aLibraryIsNotReadToSayThatItHasAClass(@TempDir Path folder) throws IOException {
		byte[] data = new byte[1000];
		Path jar = jarWith(folder.resolve("library.jar"), "a/There.class", data);
		byte[] bytes = Files.readAllBytes(jar);
		// The first byte of its compressed data, behind a local header of 30 bytes and the name: a block of no known type.
		bytes[30 + "a/There.class".length()] = 7;
		Files.write(jar, bytes);
		try (LoaderBridge.Libraries libraries = new LoaderBridge.Libraries(List.of(jar))) {
			assertThrows(ZipException.class, () -> libraries.read("a/There"));
			assertTrue(libraries.contains("a/There"));
			assertFalse(libraries.contains("a/Gone"));
		}
		LoaderBridge.Libraries closed = new LoaderBridge.Libraries(List.of(jar));
		closed.close();
		assertThrows(IllegalStateException.class, () -> closed.contains("a/There"));
	}

	/** A jar of one file. */
	private static Path jarWith(Path jar, String name, byte[] data) throws IOException {
		try (OutputStream file = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(file)) {
			zip.putNextEntry(new ZipEntry(name));
			zip.write(data);
		}
		return jar;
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
