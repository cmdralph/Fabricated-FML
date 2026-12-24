package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Jars that are found and settled as at a launch, against the made-up platform. */
abstract class SettlingCase {
	final TranslationFixture fixture = new TranslationFixture();
	@TempDir
	Path folder;
	TranslationCache cache;
	Discovery discovery;
	/** How often all mods were checked, and how often only the ones that were tried beside the others. */
	int rounds;
	int tries;

	@BeforeEach
	void start() throws IOException {
		cache = new TranslationCache(folder.resolve("game"), true, true);
		discovery = new Discovery(TestPlatform.PLATFORM, cache);
	}

	void add(String name, TestJars jar) throws IOException {
		discovery.add(Files.write(folder.resolve(name + ".jar"), jar.toBytes()));
		assertEquals(List.of(), discovery.refused());
	}

	Settling.Outcome settle(String... off) throws Exception {
		Environment environment = new Environment(false, Map.of("minecraft", "99.1", "testplatform", "5.0"), Map.of(), TestPlatform.PLATFORM.loaders());
		Translator translator = new Translator(TestPlatform.PLATFORM, TranslationFixture.seams(), cache, TestPlatform.parts(false));
		try (JarPool pool = new JarPool()) {
			discovery.checkLanguages(jars -> {
				OpenJars open = new OpenJars(jars, pool);
				return new World(fixture.game::get, languageApi()::get, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
			}, false, "build 1");
			return new Settling(discovery, TestPlatform.PLATFORM, environment, Map.of(), List.of(), EnumTable.EMPTY)
					.settle(List.of(off), (mods, checked, libraries, ids) -> {
				if (checked.size() == mods.size()) rounds++;
				else tries++;
				OpenJars open = new OpenJars(Stream.concat(mods.stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList(), pool);
				World world = new World(fixture.game::get, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
				return translator.translate(mods, checked, libraries, open, world, ids);
			});
		}
	}

	/** The interface that makes a class a mod language, and a class of the platform that has it. */
	static Map<String, byte[]> languageApi() {
		ClassWriter service = new ClassWriter(0);
		service.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, "api/Language", null, "java/lang/Object", null);
		service.visitEnd();
		byte[] base = TranslationFixture.withInterfaces(TranslationFixture.type("api/Base", null, writer -> constructor(writer, "java/lang/Object")),
				"api/Language");
		return Map.of("api/Language", service.toByteArray(), "api/Base", base, "api/Unrelated",
				TranslationFixture.type("api/Unrelated", null, writer -> constructor(writer, "java/lang/Object")));
	}

	static void constructor(ClassWriter writer, String superName) {
		MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		constructor.visitCode();
		constructor.visitVarInsn(Opcodes.ALOAD, 0);
		constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
		constructor.visitInsn(Opcodes.RETURN);
		constructor.visitMaxs(1, 1);
		constructor.visitEnd();
	}

	/** By id. */
	static List<String> loaded(Settling.Outcome outcome) {
		return outcome.resolution().loaded().stream().map(one -> one.file().first().id()).sorted().toList();
	}

	static Map<String, String> disabled(Settling.Outcome outcome) {
		return outcome.resolution().disabled().stream().collect(Collectors.toMap(one -> one.candidate().file().first().id(), one -> one.reason()));
	}

	/** A mod of one class that extends another mod's, without saying that it needs that mod. */
	static TestJars extending(String id, String superName) {
		return TranslationFixture.mod(id, "", TranslationFixture.type(id + "/Main", superName, "Lapi/Mod;", writer -> { }));
	}
}
