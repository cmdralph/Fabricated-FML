package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** A made-up game, classes for mods of {@link TestPlatform}, and one launch over them. */
class TranslationFixture {
	static final String OBJECT = "java/lang/Object";

	/** The game, untouched. */
	final Map<String, byte[]> game = new HashMap<>();
	/** The Fabric mods' classes. */
	final Map<String, byte[]> fabric = new HashMap<>();
	final ClassTweaks tweaks = new ClassTweaks();
	final Map<String, List<String>> additions = new HashMap<>();
	/** The packages of the game, its libraries and the platform, each with those above it. */
	final Set<String> packages = Set.of("game", "game.world");

	TranslationFixture() {
		game.put("game/Level", type("game/Level", null, writer -> {
			writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "secret", "I", null, null).visitEnd();
			writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "I", null, null).visitEnd();
		}));
	}

	Fence.Limits limits = Fence.Limits.DEFAULT;

	/** The game's enums that mods may add constants to. */
	EnumTable enums = EnumTable.EMPTY;
	ChangedCalls calls = ChangedCalls.EMPTY;

	/** What the build's seams are, which a mod's code and mixins are held against. */
	Seams marked = seams();

	/** The classes of mods that were read by name. */
	final Set<String> read = ConcurrentHashMap.newKeySet();

	/** A class of the game that can't be read, or null. */
	String unreadable;

	private byte[] gameClass(String name) throws IOException {
		if (name.equals(unreadable)) throw new IOException("the disk failed");
		return game.get(name);
	}

	boolean fabricHas(String name) {
		return fabric.keySet().stream().anyMatch(type -> type.startsWith(name.replace('.', '/') + "/"));
	}

	static byte[] type(String name, String annotation, Consumer<ClassWriter> body) {
		return type(name, OBJECT, annotation, body);
	}

	static byte[] type(String name, String superName, String annotation, Consumer<ClassWriter> body) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, superName, null);
		if (annotation != null) writer.visitAnnotation(annotation, true).visitEnd();
		body.accept(writer);
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** A static method that reads a static int field, or calls a static method written {@code name()V}. */
	static void uses(ClassWriter writer, String name, String owner, String member) {
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()V", null, null);
		code.visitCode();
		if (member.endsWith("()V")) {
			code.visitMethodInsn(Opcodes.INVOKESTATIC, owner, member.substring(0, member.length() - 3), "()V", false);
		} else {
			code.visitFieldInsn(Opcodes.GETSTATIC, owner, member, "I");
			code.visitInsn(Opcodes.POP);
		}
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 0);
		code.visitEnd();
	}

	/** A mixin into these classes. */
	static byte[] mixin(String name, List<String> into, Consumer<ClassWriter> body) {
		return type(name, null, writer -> {
			AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			AnnotationVisitor targets = marker.visitArray("targets");
			into.forEach(target -> targets.visit(null, target));
			targets.visitEnd();
			marker.visitEnd();
			body.accept(writer);
		});
	}

	/** The class with these interfaces in place of its own. */
	static byte[] withInterfaces(byte[] type, String... interfaces) {
		ClassWriter writer = new ClassWriter(0);
		new ClassReader(type).accept(new ClassVisitor(Opcodes.ASM9, writer) {
			@Override
			public void visit(int version, int access, String name, String signature, String superName, String[] none) {
				super.visit(version, access, name, signature, superName, interfaces);
			}
		}, 0);
		return writer.toByteArray();
	}

	/** Gives a mixin these interfaces by {@code @Implements}, all with the prefix {@code soft$}. */
	static void addImplements(ClassWriter writer, List<String> interfaces) {
		AnnotationVisitor all = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Implements;", false);
		AnnotationVisitor each = all.visitArray("value");
		for (String name : interfaces) {
			AnnotationVisitor one = each.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/Interface;");
			one.visit("iface", Type.getObjectType(name));
			one.visit("prefix", "soft$");
			one.visitEnd();
		}
		each.visitEnd();
		all.visitEnd();
	}

	/** A mixin into {@code target} that gives it an empty method of this name. */
	static byte[] mixinAdding(String name, String target, String method) {
		return mixin(name, List.of(target), writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, method, "()V", null, null);
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 1);
			code.visitEnd();
		});
	}

	/** The jar of a mod, ready for more entries. */
	static TestJars mod(String id, String toml, byte[]... classes) {
		TestJars jar = TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, toml));
		for (byte[] one : classes) jar.bytes(new ClassReader(one).getClassName() + ".class", one);
		return jar;
	}

	/** One jar's list of bundled jars, holding one library. */
	static String bundle(String artifact, String version, String path) {
		return "{\"jars\": [{\"identifier\": {\"group\": \"lib\", \"artifact\": \"" + artifact
				+ "\"}, \"version\": {\"range\": \"[1,)\", \"artifactVersion\": \"" + version + "\"}, \"path\": \"" + path + "\"}]}";
	}

	/**
	 * One launch: every jar found, translated and checked in the order given, and once more without those that can't be used.
	 * By the id of each jar's first mod.
	 */
	Map<String, Translator.Translated> launch(Path gameDir, KeyParts parts, List<Path> jars) throws IOException {
		TranslationCache cache = new TranslationCache(gameDir, true, true);
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		jars.forEach(discovery::add);
		if (!discovery.refused().isEmpty()) throw new AssertionError(discovery.refused());
		List<Discovery.Library> libraries = discovery.libraries(discovery.mods().stream().map(ModJar::candidate).toList(), new HashMap<>());
		Map<String, Translator.Translated> results = new LinkedHashMap<>();
		List<Path> all = Stream.concat(discovery.mods().stream().map(ModJar::path), libraries.stream().map(Discovery.Library::path)).toList();
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(all, pool);
			World world = new World(this::gameClass, ClassBytesSource.EMPTY, name -> {
				read.add(name);
				return ((ClassBytesSource) fabric::get).or(open).read(name);
			}, tweaks, additions, this::fabricHas, packages::contains);
			Translator translator = new Translator(TestPlatform.PLATFORM, marked, enums, calls, cache, parts, limits);
			List<ModJar> left = new ArrayList<>(discovery.mods());
			while (!left.isEmpty()) {
				List<Translator.Translated> found = translator.translate(left, left, libraries, open, world, Set.of());
				found.forEach(one -> results.put(one.mod().file().first().id(), one));
				left.removeAll(found.stream().map(Translator.Translated::mod).toList());
			}
		}
		cache.finish(3);
		return results;
	}

	static Seams seams() {
		try {
			return Seams.parse("{\"seams\": [{\"id\": \"level\", \"configs\": [], \"triggers\": [\"game/Level\"]}]}");
		} catch (JsonException e) {
			throw new AssertionError(e);
		}
	}
}
