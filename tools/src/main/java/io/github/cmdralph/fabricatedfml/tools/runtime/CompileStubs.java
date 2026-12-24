package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Writes the declarations of the game's classes with the members the platform adds to them, generated and by hand, for our
 * own code to compile against. They hold no code and never leave the build. Added members are public here whatever they really
 * are, because javac doesn't know that a mixin's code runs inside its target; what our code may not reach is opened by the
 * class tweaker when the runtime library is put together.
 *
 * <p>Arguments: the output folder, the listing of the generated members, the folder of their recipes, the folder of
 * generated classes, then the class path the game's classes are on. Where the compiler's game is as the game ships, as on
 * Forge, these go before them: {@code --tweaks <class tweaker> --shapes <shapes.json> --patched <jar> --forge <jar,...>};
 * the stubs then carry what the first two change (see {@link Reshaped}).
 */
public final class CompileStubs {
	private CompileStubs() {
	}

	public static void main(String[] given) throws IOException, JsonException {
		LeadingOptions options = LeadingOptions.of(given, Set.of("tweaks", "shapes", "patched", "forge"));
		String[] args = options.rest();
		Path out = Path.of(args[0]);
		Map<String, byte[]> recipes = files(Path.of(args[2]), ClassRecipes.SUFFIX);
		Map<String, byte[]> generated = files(Path.of(args[3]), ".class");
		Map<String, byte[]> game = Jars.read(Stream.of(args).skip(4).map(Path::of).filter(Files::isRegularFile).toList());
		Map<String, List<String>> byHand = ByHand.of(Json.parseObject(Files.readString(Path.of(args[1])), Integer.MAX_VALUE));
		Reshaped reshaped = options.named().isEmpty() ? null : reshaped(options.named());
		for (Map.Entry<String, byte[]> stub : stubs(recipes, generated, byHand, game, reshaped).entrySet()) {
			Path file = out.resolve(stub.getKey());
			Files.createDirectories(file.getParent());
			Files.write(file, stub.getValue());
		}
	}

	private static Reshaped reshaped(Map<String, String> options) throws IOException, JsonException {
		for (String needed : List.of("tweaks", "shapes", "patched", "forge")) {
			if (!options.containsKey(needed)) throw new IllegalArgumentException("Missing option --" + needed);
		}
		return new Reshaped(Files.readString(Path.of(options.get("tweaks"))), ClassShapes.parse(Files.readString(Path.of(options.get("shapes")))),
				Jars.read(List.of(Path.of(options.get("patched")))), Jars.read(Stream.of(options.get("forge").split(",")).map(Path::of).toList()));
	}

	private static Map<String, byte[]> files(Path root, String suffix) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(root)) {
			for (Path path : paths.filter(one -> one.toString().endsWith(suffix)).toList()) {
				files.put(root.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
			}
		}
		return files;
	}

	/**
	 * @param recipes   the files of the members' recipes
	 * @param generated the classes generated beside them, by path
	 */
	static Map<String, byte[]> stubs(Map<String, byte[]> recipes, Map<String, byte[]> generated, Map<String, List<String>> byHand,
			Map<String, byte[]> game) {
		return stubs(recipes, generated, byHand, game, null);
	}

	/** @param reshaped what else the stubs carry, or null where the compiler's game has it */
	static Map<String, byte[]> stubs(Map<String, byte[]> recipes, Map<String, byte[]> generated, Map<String, List<String>> byHand,
			Map<String, byte[]> game, Reshaped reshaped) {
		Map<String, ClassNode> targets = new TreeMap<>();
		recipes.values().forEach(data -> {
			ClassNode members = read(data);
			add(targets.computeIfAbsent(members.name, name -> declared(game, name)), members);
		});
		generated.forEach((path, data) -> {
			String name = path.substring(0, path.length() - ".class".length());
			int inner = name.lastIndexOf('$');
			// javac can't name an anonymous class; one inside an added class is in that class's own list already.
			if (inner < 0 || Character.isDigit(name.charAt(inner + 1)) || !game.containsKey(name.substring(0, inner) + ".class")) return;
			ClassNode outer = targets.computeIfAbsent(name.substring(0, inner), key -> declared(game, key));
			outer.innerClasses.add(new InnerClassNode(name, outer.name, name.substring(inner + 1), read(data).access & ~Opcodes.ACC_SUPER | Opcodes.ACC_STATIC));
		});
		byHand.forEach((target, members) -> declare(targets.computeIfAbsent(target, name -> declared(game, name)), members));
		if (reshaped != null) {
			reshaped.targets(game, generated).forEach(target -> targets.computeIfAbsent(target, name -> declared(game, name)));
			targets.values().forEach(reshaped::apply);
		}
		Map<String, byte[]> stubs = new TreeMap<>();
		targets.forEach((name, node) -> {
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			stubs.put(name + ".class", writer.toByteArray());
		});
		// Classes that are new as a whole.
		stubs.putAll(generated);
		if (reshaped != null) reshaped.addPlatform(game, stubs);
		return stubs;
	}

	private static ClassNode read(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
		return node;
	}

	private static ClassNode declared(Map<String, byte[]> game, String name) {
		byte[] data = game.get(name + ".class");
		if (data == null) throw new IllegalStateException("The class path has no " + name);
		return read(data);
	}

	/** Adds what a file of recipes has that the game's class doesn't: its recipes for the game's own methods add nothing. */
	private static void add(ClassNode target, ClassNode members) {
		Set<String> present = new HashSet<>();
		target.fields.forEach(field -> present.add(field.name));
		target.methods.forEach(method -> present.add(method.name + method.desc));
		for (FieldNode field : members.fields) {
			if (!present.add(field.name)) continue;
			field.access = open(field.access);
			target.fields.add(field);
		}
		for (MethodNode method : members.methods) {
			// javac wouldn't see a synthetic one.
			if ((method.access & Opcodes.ACC_SYNTHETIC) != 0 || method.name.equals("<clinit>") || !present.add(method.name + method.desc)) continue;
			method.access = open(method.access);
			target.methods.add(method);
		}
	}

	/** Members of which only the name and type are known. A class with a constructor among them can be extended, as writing it takes. */
	private static void declare(ClassNode target, List<String> members) {
		for (String member : members) {
			int desc = member.indexOf('(');
			if (desc < 0) {
				String name = member.substring(0, member.indexOf(':'));
				if (target.fields.stream().anyMatch(field -> field.name.equals(name))) continue;
				target.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, name, member.substring(name.length() + 1), null, null));
				continue;
			}
			target.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, member.substring(0, desc), member.substring(desc), null, null));
			if (!member.startsWith("<init>")) continue;
			target.access &= ~Opcodes.ACC_FINAL;
			target.innerClasses.stream().filter(inner -> inner.name.equals(target.name)).forEach(inner -> inner.access &= ~Opcodes.ACC_FINAL);
			target.methods.stream().filter(method -> method.name.equals("<init>")).forEach(method -> method.access = open(method.access));
		}
	}

	private static int open(int access) {
		return access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC;
	}
}
