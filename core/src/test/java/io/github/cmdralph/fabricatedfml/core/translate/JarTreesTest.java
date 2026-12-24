package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ModuleVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class JarTreesTest {
	@TempDir
	Path folder;

	private JarTree tree(String fileName, TestJars jar) throws IOException {
		try (SafeArchive archive = SafeArchive.open(jar.write(folder.resolve("a.jar")), ArchiveLimits.DEFAULTS)) {
			return JarTrees.of(archive, fileName, List.of());
		}
	}

	private static TestJars manifest(String lines) {
		return TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n" + lines + "\n");
	}

	private static byte[] moduleInfo(String name) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_MODULE, "module-info", null, null, null);
		ModuleVisitor module = writer.visitModule(name, 0, null);
		module.visitRequire("java.base", Opcodes.ACC_MANDATED, null);
		module.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	@Test
	void aLibraryIsKnownByItsModulesName() throws IOException {
		assertEquals("says.so", tree("x.jar", manifest("Automatic-Module-Name: not.this\n").bytes("module-info.class", moduleInfo("says.so"))).id());
		assertEquals("in.its.manifest", tree("x.jar", manifest("Automatic-Module-Name: in.its.manifest\n")).id());
		// Bytes that are no module say nothing.
		assertEquals("x", tree("x.jar", TestJars.create().text("module-info.class", "none")).id());
		assertEquals("kotlin.stdlib.jdk8", tree("kotlin-stdlib-jdk8-2.4.21.jar", manifest("")).id());
	}

	/** As FML makes a module's name of its file's. */
	@Test
	void aFileNameMakesAModuleName() {
		// Only the version goes, not what follows it.
		assertEquals("some.lib.all", JarTrees.moduleName("some_lib-1.0.2-all.jar"));
		assertEquals("a._2b._new", JarTrees.moduleName("--a..2b+new--.jar"));
		assertEquals("plain", JarTrees.moduleName("plain"));
	}

	@Test
	void whatTheManifestCallsAModCountsAsOne() throws IOException {
		assertEquals(false, tree("x.jar", manifest("FMLModType: GAMELIBRARY\n")).game());
		assertEquals(false, tree("x.jar", manifest("")).game());
		assertEquals(true, tree("x.jar", manifest("FMLModType: MOD\n")).game());
	}

	@Test
	void whatThePlatformBundlesIsReadAsItWasWritten() throws JsonException {
		JarTree platform = JarTree.library("universal.jar", "universal", null, true);
		JarTree extras = JarTree.library("extras.jar", "extras.module", "1.5.2", false);
		platform.bundle(new NestedJar("g", "extras", "[1,)", "1.5", "META-INF/jarjar/extras.jar", true), extras);
		extras.bundle(new NestedJar("", "inner", "[2]", "2", "inner.jar"), JarTree.library("inner.jar", "inner", null, true));

		JarTree read = JarTrees.platform("testplatform", JarTrees.write(platform));
		assertEquals("testplatform", read.id());
		assertEquals(true, read.game());
		JarTree.Bundled one = read.bundled().get(0);
		assertEquals(platform.bundled().get(0).entry(), one.entry());
		assertEquals("extras.module", one.jar().id());
		assertEquals("1.5.2", one.jar().version());
		assertEquals(extras.bundled().get(0).entry(), one.jar().bundled().get(0).entry());
		assertEquals(true, one.jar().bundled().get(0).jar().game());
		assertEquals(JarTrees.write(platform), JarTrees.write(read));
		assertThrows(JsonException.class, () -> JarTrees.platform("testplatform", "{\"jars\": [{}]}"));
		assertThrows(JsonException.class, () -> JarTrees.platform("testplatform", "{\"jars\": [1]}"));
	}
}
