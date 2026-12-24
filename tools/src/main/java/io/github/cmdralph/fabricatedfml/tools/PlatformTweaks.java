package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.signature.SignatureWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.access.AccessTransformer;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;

/** The platform's own access transformers and added interfaces as one class tweaker file. */
public final class PlatformTweaks {
	static final String INTERFACES = "META-INF/injected-interfaces.json";
	/** The packages Fabric Loader applies class tweakers to. */
	private static final List<String> PACKAGES = List.of("net/minecraft/", "com/mojang/minecraft/", "com/mojang/rubydung/",
			"com/mojang/blaze3d/", "com/mojang/renderpearl/", "com/mojang/math/", "com/mojang/realmsclient/");

	public static final Predicate<String> TWEAKABLE = name -> PACKAGES.stream().anyMatch(name::startsWith);

	/** @param notes a line for each directive or interface that has no effect, or less effect than on the platform */
	record Result(ClassTweaks tweaks, List<String> notes) {
	}

	private PlatformTweaks() {
	}

	static void run(Options options) throws IOException, MetadataException {
		Map<String, byte[]> vanilla = Jars.read(options.paths("vanilla"));
		PlatformKind kind = PlatformKind.NEOFORGE;
		Result result;
		if (options.has("forge")) {
			PlatformInputs forge = PlatformInputs.read(options, vanilla);
			kind = forge.kind();
			result = read(kind, vanilla, NestedClasses.align(vanilla, forge.patched()), forge.platform());
		} else {
			result = read(vanilla, Jars.read(List.of(options.path("neoforge"))));
		}
		String text = result.tweaks().write(kind.namespace());
		Coverage.write(options.path("out"), text);
		if (options.has("notes")) Coverage.write(options.path("notes"), String.join("\n", result.notes()) + "\n");
		Map<String, Long> counts = new TreeMap<>();
		text.lines().skip(1).forEach(line -> counts.merge(line.substring(0, line.indexOf('\t')), 1L, Long::sum));
		System.out.println("Tweaks: " + counts + ", " + result.notes().size() + " notes");
	}

	/**
	 * @param vanilla the game's files
	 * @param neoforge the platform jar's files: its {@code mods.toml}, the access transformers that names, and the list of
	 *                 injected interfaces
	 */
	static Result read(Map<String, byte[]> vanilla, Map<String, byte[]> neoforge) throws IOException, MetadataException {
		return read(PlatformKind.NEOFORGE, vanilla, Map.of(), neoforge);
	}

	/**
	 * @param patched the patched game's files, which say what interfaces are added where the platform doesn't list them
	 */
	static Result read(PlatformKind kind, Map<String, byte[]> vanilla, Map<String, byte[]> patched, Map<String, byte[]> platform)
			throws IOException, MetadataException {
		ClassTweaks tweaks = new ClassTweaks();
		List<String> notes = new ArrayList<>();
		ClassIndex game = new ClassIndex(Jars.classes(vanilla));
		for (String path : transformers(kind, platform)) {
			AccessTransformer.parse(text(platform, path)).convert(game, TWEAKABLE, tweaks, notes);
		}
		widen(vanilla, patched, tweaks);
		if (kind.interfaces() == null) add(vanilla, patched, tweaks, notes);
		else if (platform.containsKey(kind.interfaces())) inject(vanilla, platform, tweaks, notes);
		return new Result(tweaks, notes);
	}

	private static List<String> transformers(PlatformKind kind, Map<String, byte[]> platform) throws MetadataException {
		if (kind.metadata() == null) return List.of(kind.transformer());
		if (!platform.containsKey(kind.metadata())) throw new MetadataException("The platform jar has no mods.toml");
		return ModsTomlParser.parse(text(platform, kind.metadata()), null).accessTransformers();
	}

	/**
	 * The interfaces the platform adds to each class of the game, by the class's internal name, each with its type
	 * arguments as the platform writes them.
	 */
	static Map<String, List<String>> injected(PlatformKind kind, Map<String, byte[]> vanilla, Map<String, byte[]> patched,
			Map<String, byte[]> platform) throws MetadataException {
		return kind.interfaces() == null ? added(vanilla, patched) : injected(platform);
	}

	/** What the patched classes implement and the game's don't, each as a class tweaker writes it. */
	private static Map<String, List<String>> added(Map<String, byte[]> vanilla, Map<String, byte[]> patched) {
		Map<String, List<String>> added = new TreeMap<>();
		vanilla.forEach((path, bytes) -> {
			byte[] after = patched.get(path);
			String name = path.endsWith(".class") ? path.substring(0, path.length() - 6) : null;
			if (name == null || after == null || !TWEAKABLE.test(name) || NestedClasses.isNumbered(name)) return;
			ClassNode game = NestedClasses.node(bytes, ClassReader.SKIP_CODE);
			ClassNode node = NestedClasses.node(after, ClassReader.SKIP_CODE);
			Map<String, String> written = written(node.signature);
			List<String> types = node.interfaces.stream().filter(type -> !game.interfaces.contains(type))
					.map(type -> written.getOrDefault(type, type)).toList();
			if (!types.isEmpty()) added.put(name, types);
		});
		return added;
	}

	/** The interfaces of a class signature with type arguments, by their names. */
	private static Map<String, String> written(String signature) {
		List<SignatureWriter> interfaces = new ArrayList<>();
		if (signature != null) {
			new SignatureReader(signature).accept(new SignatureVisitor(Opcodes.ASM9) {
				@Override
				public SignatureVisitor visitInterface() {
					SignatureWriter writer = new SignatureWriter();
					interfaces.add(writer);
					return writer;
				}
			});
		}
		Map<String, String> written = new TreeMap<>();
		for (SignatureWriter writer : interfaces) {
			// Between the L and the semicolon.
			String type = writer.toString().substring(1, writer.toString().length() - 1);
			int generics = type.indexOf('<');
			if (generics > 0) written.put(type.substring(0, generics), type);
		}
		return written;
	}

	private static void add(Map<String, byte[]> vanilla, Map<String, byte[]> patched, ClassTweaks tweaks, List<String> notes) {
		added(vanilla, patched).forEach((target, types) -> types.forEach(type -> tweaks.addInterface(target, type)));
		vanilla.forEach((path, bytes) -> {
			byte[] after = patched.get(path);
			String name = path.endsWith(".class") ? path.substring(0, path.length() - 6) : null;
			if (name == null || after == null || !TWEAKABLE.test(name) || NestedClasses.isNumbered(name)) return;
			List<String> gone = new ArrayList<>(NestedClasses.node(bytes, ClassReader.SKIP_CODE).interfaces);
			gone.removeAll(NestedClasses.node(after, ClassReader.SKIP_CODE).interfaces);
			gone.forEach(type -> notes.add("interface: the platform takes " + type + " from " + name + ", which stays"));
		});
	}

	/**
	 * What the patches themselves make public or protected, beside the access transformers. Mods use it, and so do classes of
	 * the platform's. What they only open to its package is for the patched code there, which is brought over as a hook or not
	 * at all.
	 */
	private static void widen(Map<String, byte[]> vanilla, Map<String, byte[]> patched, ClassTweaks tweaks) {
		vanilla.forEach((path, bytes) -> {
			byte[] after = patched.get(path);
			String name = path.endsWith(".class") ? path.substring(0, path.length() - 6) : null;
			if (name == null || after == null || !TWEAKABLE.test(name) || NestedClasses.isNumbered(name)) return;
			ClassNode game = NestedClasses.node(bytes, ClassReader.SKIP_CODE);
			ClassNode node = NestedClasses.node(after, ClassReader.SKIP_CODE);
			if (isWider(access(node), access(game))) tweaks.accessibleClass(name);
			Map<String, Integer> before = new TreeMap<>();
			game.methods.forEach(method -> before.put(method.name + method.desc, method.access));
			game.fields.forEach(field -> before.put(field.name + ":" + field.desc, field.access));
			for (MethodNode method : node.methods) {
				Integer access = before.get(method.name + method.desc);
				if (access != null && isWider(method.access, access)) tweaks.accessibleMethod(name, method.name, method.desc);
			}
			for (FieldNode field : node.fields) {
				Integer access = before.get(field.name + ":" + field.desc);
				if (access != null && isWider(field.access, access)) tweaks.accessibleField(name, field.name, field.desc);
			}
		});
	}

	/** A nested class has its access as the source gives it in its own entry among the nested classes. */
	private static int access(ClassNode node) {
		return node.innerClasses.stream().filter(inner -> inner.name.equals(node.name)).findFirst().map(inner -> inner.access).orElse(node.access);
	}

	private static boolean isWider(int after, int before) {
		if ((after & Opcodes.ACC_PUBLIC) != 0) return (before & Opcodes.ACC_PUBLIC) == 0;
		return (after & Opcodes.ACC_PROTECTED) != 0 && (before & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0;
	}

	private static String text(Map<String, byte[]> files, String path) throws MetadataException {
		byte[] data = files.get(path);
		if (data == null) throw new MetadataException("The platform jar has no " + path);
		return new String(data, StandardCharsets.UTF_8);
	}

	/** The interfaces the platform adds to each class, by the class's internal name, as the platform writes them. */
	static Map<String, List<String>> injected(Map<String, byte[]> neoforge) throws MetadataException {
		Map<String, List<String>> injected = new TreeMap<>();
		if (!neoforge.containsKey(INTERFACES)) return injected;
		try {
			Json.parseObject(text(neoforge, INTERFACES)).forEach((target, types) -> injected.put(target,
					Json.asList(types).stream().map(String::valueOf).toList()));
		} catch (JsonException e) {
			throw new MetadataException(INTERFACES + " can't be read: " + e.getMessage());
		}
		return injected;
	}

	private static void inject(Map<String, byte[]> vanilla, Map<String, byte[]> neoforge, ClassTweaks tweaks, List<String> notes)
			throws MetadataException {
		List<String> classes = vanilla.keySet().stream().flatMap(path -> path.endsWith(".class")
				? Stream.of(path.substring(0, path.length() - 6)) : Stream.empty()).toList();
		for (Map.Entry<String, List<String>> entry : injected(neoforge).entrySet()) {
			String target = entry.getKey();
			byte[] bytes = vanilla.get(target + ".class");
			if (!TWEAKABLE.test(target) || bytes == null) {
				notes.add("injected interface: not a class of the game: " + target);
				continue;
			}
			String signature = NestedClasses.node(bytes, ClassReader.SKIP_CODE).signature;
			for (String type : entry.getValue()) {
				try {
					tweaks.addInterface(target, InterfaceSignature.of(type, target, signature, classes));
				} catch (IllegalArgumentException e) {
					int generics = type.indexOf('<');
					tweaks.addInterface(target, generics < 0 ? type : type.substring(0, generics));
					notes.add("injected interface: " + target + " gets " + type + " without its type arguments: " + e.getMessage());
				}
			}
		}
	}
}
