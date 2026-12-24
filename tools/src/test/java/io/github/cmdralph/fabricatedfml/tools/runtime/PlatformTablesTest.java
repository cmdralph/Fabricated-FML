package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPatch;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;
import io.github.cmdralph.fabricatedfml.core.translate.JarTrees;
import io.github.cmdralph.fabricatedfml.tools.Jars;

class PlatformTablesTest {
	private static void add(Map<String, byte[]> files, String name, String parent, String constructor, String... permitted) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, parent, null);
		for (String one : permitted) writer.visitPermittedSubclass(one);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", constructor, null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", "()V", false);
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		writer.visitEnd();
		files.put(name + ".class", writer.toByteArray());
	}

	private static void nest(Path folder, String name, String host) throws IOException {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, name, null, "java/lang/Object", null);
		if (host != null) writer.visitNestHost(host);
		writer.visitEnd();
		Path file = folder.resolve(name + ".class");
		Files.createDirectories(file.getParent());
		Files.write(file, writer.toByteArray());
	}

	@Test
	void findsNewSuperclassesAndOpenedClasses(@TempDir Path temp) throws JsonException, IOException {
		Map<String, byte[]> game = new TreeMap<>();
		Map<String, byte[]> patched = new TreeMap<>();
		add(game, "g/Same", "java/lang/Object", "()V");
		add(patched, "g/Same", "java/lang/Object", "()V");
		add(game, "g/Moved", "java/lang/Object", "()V");
		add(patched, "g/Moved", "p/Base", "()V");
		add(game, "g/Other", "java/lang/Object", "()V");
		add(patched, "g/Other", "p/Picky", "()V");
		add(game, "g/Same$1", "java/lang/Object", "()V");
		add(patched, "g/Same$1", "p/Base", "()V");
		add(game, "g/Sealed", "java/lang/Object", "()V", "g/Only");
		add(patched, "g/Sealed", "java/lang/Object", "()V");
		add(patched, "p/Base", "java/lang/Object", "()V");
		add(patched, "p/Picky", "java/lang/Object", "(I)V");

		Path generated = temp.resolve("classes");
		nest(generated, "g/Same$In$New", "g/Same");
		nest(generated, "g/Same$ffml$1", "g/Same");
		// A class that is new as a whole names its own.
		nest(generated, "p/New$In", "p/New");
		nest(generated, "g/Apart", null);

		List<Path> folders = List.of(generated, temp.resolve("none"));
		PlatformTables.Found found = PlatformTables.shapes(game, Jars.classes(patched), folders, "{\"classes\": [{\"target\": \"g/Same\"}]}");
		assertEquals(Map.of("g/Same", List.of("g/Same$In$New", "g/Same$ffml$1")), found.shapes().nested());
		assertEquals(Map.of(), found.shapes().constructors());
		assertEquals(Map.of("g/Moved", "p/Base"), found.shapes().superclasses());
		assertEquals(Set.of("g/Sealed"), found.shapes().unsealed());
		assertEquals(Set.of("g/Other"), found.unfit());

		// One whose constructors the hooks replace goes in although it takes other arguments.
		String listing = "{\"classes\": [{\"target\": \"g/Other\", \"superclass\": \"p/Picky\"}]}";
		PlatformTables.Found replaced = PlatformTables.shapes(game, Jars.classes(patched), folders, listing);
		assertEquals(Map.of("g/Moved", "p/Base", "g/Other", "p/Picky"), replaced.shapes().superclasses());
		assertEquals(Set.of(), replaced.unfit());
		assertThrows(JsonException.class, () -> PlatformTables.shapes(game, Jars.classes(patched), folders, "{}"));
	}

	private static final String ENUMS = "net/neoforged/fml/common/asm/enumextension/";

	/** A class whose constructor keeps its number and then calls its superclass's with these arguments. */
	private static byte[] handing(String parent, String constructor, String call, Consumer<MethodVisitor> arguments) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "g/Part", null, parent, null);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", constructor, null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		arguments.accept(method);
		method.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", call, false);
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** What the launch calls instead, where the platform's constructor isn't put in the place of the game's. */
	@Test
	void findsHowToCallANewSuperclassWithoutTheHook() throws JsonException, IOException {
		Map<String, byte[]> game = new TreeMap<>();
		Map<String, byte[]> patched = new TreeMap<>();
		game.put("g/Part.class", handing("java/lang/Object", "(Lg/Owner;J)V", "()V", method -> { }));
		add(patched, "p/Base", "java/lang/Object", "(Ljava/lang/Class;Lg/Owner;ZII)V");
		patched.put("g/Part.class", handing("p/Base", "(Lg/Owner;J)V", "(Ljava/lang/Class;Lg/Owner;ZII)V", method -> {
			method.visitLdcInsn(Type.getObjectType("g/Part"));
			method.visitVarInsn(Opcodes.ALOAD, 1);
			method.visitInsn(Opcodes.ICONST_1);
			method.visitIntInsn(Opcodes.SIPUSH, 300);
			method.visitLdcInsn(100000);
		}));
		String listing = "{\"classes\": [{\"target\": \"g/Part\", \"superclass\": \"p/Base\"}]}";
		PlatformTables.Found found = PlatformTables.shapes(game, Jars.classes(patched), List.of(), listing);
		assertEquals(Map.of("g/Part", Map.of("<init>(Lg/Owner;J)V",
				List.of("(Ljava/lang/Class;Lg/Owner;ZII)V", "Lg/Part;", "1", "=1", "=300", "=100000"))),
				found.shapes().superCalls());

		// An argument that the platform's constructor has to work out can't be handed over without it.
		patched.put("g/Part.class", handing("p/Base", "(Lg/Owner;J)V", "(Ljava/lang/Class;Lg/Owner;)V", method -> {
			method.visitLdcInsn(Type.getObjectType("g/Part"));
			method.visitMethodInsn(Opcodes.INVOKESTATIC, "g/Owner", "of", "()Lg/Owner;", false);
		}));
		assertThrows(IllegalStateException.class, () -> PlatformTables.shapes(game, Jars.classes(patched), List.of(), listing));
	}

	/** What mods add constants to loses the flag where they do; the rest the shapes make concrete. */
	@Test
	void findsTheClassesThatThePlatformMakesConcrete() throws JsonException, IOException {
		Map<String, byte[]> game = new TreeMap<>();
		Map<String, byte[]> patched = new TreeMap<>();
		for (String name : List.of("g/Opened", "g/Stays", "g/Extensible")) {
			game.put(name + ".class", flagged(name, Opcodes.ACC_ABSTRACT));
			patched.put(name + ".class", flagged(name, name.equals("g/Stays") ? Opcodes.ACC_ABSTRACT : 0,
					name.equals("g/Extensible") ? new String[] {ENUMS + "IExtensibleEnum"} : new String[0]));
		}
		PlatformTables.Found found = PlatformTables.shapes(game, Jars.classes(patched), List.of(), "{\"classes\": []}");
		assertEquals(Set.of("g/Opened"), found.shapes().concrete());
	}

	private static byte[] flagged(String name, int flags, String... interfaces) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | flags, name, null, "java/lang/Object", interfaces);
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** An enum with one constant and these constructors; the platform's is extensible and names its first parameter. */
	private static byte[] kind(boolean extensible, String... constructors) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ENUM | Opcodes.ACC_SUPER, "g/Kind", null, "java/lang/Enum",
				extensible ? new String[] {ENUMS + "IExtensibleEnum"} : null);
		if (extensible) {
			writer.visitAnnotation("L" + ENUMS + "NamedEnum;", false).visitEnd();
			AnnotationVisitor network = writer.visitAnnotation("L" + ENUMS + "NetworkedEnum;", true);
			network.visitEnum("value", "L" + ENUMS + "NetworkedEnum$NetworkCheck;", "CLIENTBOUND");
			network.visitEnd();
		}
		int constant = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM;
		writer.visitField(constant, "FIRST", "Lg/Kind;", null, null).visitEnd();
		for (String descriptor : constructors) {
			MethodVisitor method = writer.visitMethod(Opcodes.ACC_PRIVATE, "<init>", descriptor, null, null);
			if (descriptor.endsWith("J)V")) method.visitAnnotation("L" + ENUMS + "ReservedConstructor;", false).visitEnd();
			method.visitEnd();
		}
		writer.visitEnd();
		return writer.toByteArray();
	}

	@Test
	void listsTheExtensibleEnumsWithTheConstructorsThatAreThere() throws JsonException {
		Map<String, byte[]> game = new TreeMap<>();
		add(game, "g/Other", "java/lang/Object", "()V");
		game.put("g/Kind.class", kind(false, "(Ljava/lang/String;I)V"));
		Map<String, byte[]> patched = new TreeMap<>(game);
		patched.put("g/Kind.class", kind(true, "(Ljava/lang/String;I)V", "(Ljava/lang/String;ILjava/lang/String;)V", "(Ljava/lang/String;II)V",
				"(Ljava/lang/String;IZ)V", "(Ljava/lang/String;IJ)V"));
		String answer = "g/Kind#getExtensionInfo()L" + ENUMS + "ExtensionInfo;";
		String listing = "{\"classes\": [{\"target\": \"g/Kind\", \"methods\": [\"" + answer + "\"], "
				+ "\"constructors\": [\"g/Kind#<init>(Ljava/lang/String;ILjava/lang/String;)V\"]}], "
				+ "\"left-out\": [{\"key\": \"g/Kind#<init>(Ljava/lang/String;IZ)V\", \"reason\": \"by-hand\"}]}";
		EnumTable table = PlatformTables.enums(game, Jars.classes(patched), listing);
		assertEquals(new EnumTable(ENUMS, Map.of("g/Kind", new EnumInfo(Set.of("FIRST"),
				Set.of("(Ljava/lang/String;I)V", "(Ljava/lang/String;ILjava/lang/String;)V", "(Ljava/lang/String;IZ)V"), Set.of("(Ljava/lang/String;II)V"),
				-1, 0, "CLIENTBOUND", EnumPatch.NONE))), table);
		assertThrows(IllegalStateException.class,
				() -> PlatformTables.enums(game, Jars.classes(patched), "{\"classes\": [], \"left-out\": []}"));
	}

	@Test
	void takesConstructorsFromTheListing() throws JsonException {
		assertEquals(Map.of("g/A", List.of("(J)V"), "g/C", List.of("()V")), PlatformTables.constructors("{\"classes\": ["
				+ "{\"target\": \"g/A\", \"constructors\": [\"g/A#<init>(J)V\"]}, {\"target\": \"g/B\", \"constructors\": []}], \"left-out\": ["
				+ "{\"key\": \"g/C#<init>()V\", \"reason\": \"by-hand\"}, {\"key\": \"g/C#x:I\", \"reason\": \"by-hand\"}, {\"key\": \"g/D#<init>()V\", \"reason\": \"unresolved\"}]}"));
		assertThrows(JsonException.class, () -> PlatformTables.constructors("{}"));
		assertThrows(JsonException.class, () -> PlatformTables.constructors("{\"classes\": [{\"target\": \"g/A\"}]}"));
		assertThrows(JsonException.class, () -> PlatformTables.constructors("{\"classes\": [{\"target\": \"g/A\", \"constructors\": [\"g/B#<init>()V\"]}]}"));
	}

	@Test
	void writesWhatThePlatformsJarBundles(@TempDir Path temp) throws IOException, JsonException, MetadataException {
		String list = "{\"jars\": [{\"identifier\": {\"group\": \"g\", \"artifact\": \"%s\"}, \"version\": "
				+ "{\"range\": \"[1,)\", \"artifactVersion\": \"1.0\"}, \"path\": \"%s\"}]}";
		byte[] deep = jar("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nAutomatic-Module-Name: deep\n\n".getBytes(StandardCharsets.UTF_8));
		byte[] extras = jar("META-INF/jarjar/metadata.json", String.format(list, "deep", "deep.jar").getBytes(StandardCharsets.UTF_8), "deep.jar", deep);
		Path platform = Files.write(temp.resolve("universal.jar"), jar("META-INF/jarjar/metadata.json",
				String.format(list, "extras", "jars/extras-1.0.jar").getBytes(StandardCharsets.UTF_8), "jars/extras-1.0.jar", extras));

		JarTree read = JarTrees.platform("neoforge", PlatformTables.bundled(platform));
		JarTree one = read.bundled().get(0).jar();
		assertEquals("extras", one.id());
		assertEquals("extras-1.0.jar", one.name());
		assertEquals("extras", read.bundled().get(0).entry().artifact());
		assertEquals("deep", one.bundled().get(0).jar().id());

		Path broken = Files.write(temp.resolve("broken.jar"), jar("META-INF/jarjar/metadata.json",
				String.format(list, "gone", "gone.jar").getBytes(StandardCharsets.UTF_8)));
		assertThrows(IOException.class, () -> PlatformTables.bundled(broken));
	}

	/** A jar of these entries, given as name and bytes in turn. */
	private static byte[] jar(Object... entries) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (int i = 0; i < entries.length; i += 2) {
				zip.putNextEntry(new ZipEntry((String) entries[i]));
				zip.write((byte[]) entries[i + 1]);
				zip.closeEntry();
			}
		}
		return bytes.toByteArray();
	}
}
