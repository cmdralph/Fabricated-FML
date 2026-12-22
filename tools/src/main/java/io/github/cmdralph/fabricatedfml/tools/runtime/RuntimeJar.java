package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.bytecode.AddedConstructors;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.Additions;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

/**
 * Puts the runtime library together: our own classes, then the platform's jars as they are published, less what only its
 * own launcher uses. Calls that need the platform's class loading go to ours instead. What our mixins add to the game is
 * listed in {@code fabricated-fml/additions.json}, for the checks of mods, and what the generated members need opened is
 * added to the class tweaker.
 *
 * <p>Arguments: the output, the file of rules, the listing of the generated members, the folders of our classes and resources, and single files for the
 * top, separated by commas, then the jars.
 */
public final class RuntimeJar {
	private static final String SERVICES = "META-INF/services/";
	private static final String EXTENSIONS = "fabricated-fml.extensions.mixins.json";
	static final String ADDITIONS = "fabricated-fml/additions.json";
	private static final String TWEAKS = "fabricated-fml/runtime.classtweaker";

	private RuntimeJar() {
	}

	public static void main(String[] args) throws IOException, JsonException {
		Rules rules = Rules.parse(Files.readAllLines(Path.of(args[1])));
		Map<String, byte[]> ours = new TreeMap<>();
		for (String one : args[3].split(",")) {
			Path path = Path.of(one);
			if (Files.isRegularFile(path)) ours.put(path.getFileName().toString(), Files.readAllBytes(path));
			else ours.putAll(folder(path));
		}
		WrittenConstructors.convert(ours);
		OurMixins.list(ours, EXTENSIONS);
		OurMixins.openStatics(ours);
		Map<String, Object> additions = additions(ours);
		Map<String, Object> listing = Json.parseObject(Files.readString(Path.of(args[2])), Integer.MAX_VALUE);
		requireListed(listing, additions, ours);
		open(listing, ours);
		ours.put(ADDITIONS, Json.write(additions, true).getBytes(StandardCharsets.UTF_8));
		List<Map<String, byte[]>> jars = new ArrayList<>();
		for (int i = 4; i < args.length; i++) jars.add(Jars.read(List.of(Path.of(args[i]))));
		Path out = Path.of(args[0]);
		Files.createDirectories(out.toAbsolutePath().getParent());
		DeterministicJarWriter.write(out, merge(ours, jars, rules));
	}

	/** Adds to the class tweaker what the generated members need opened beyond the platform's access transformers. */
	static void open(Map<String, Object> listing, Map<String, byte[]> ours) {
		if (!(listing.get("tweaks") instanceof List<?> lines)) throw new IllegalStateException("The listing has no tweaks");
		if (lines.isEmpty()) return;
		byte[] data = ours.get(TWEAKS);
		if (data == null) throw new IllegalStateException("There is no " + TWEAKS + " to add to");
		String text = new String(data, StandardCharsets.UTF_8);
		String header = text.lines().findFirst().orElse("");
		ClassTweaks tweaks = ClassTweaks.read(text);
		StringBuilder more = new StringBuilder(header).append('\n');
		lines.forEach(line -> more.append(line).append('\n'));
		tweaks.addAll(ClassTweaks.read(more.toString()));
		ours.put(TWEAKS, tweaks.write(header.substring(header.lastIndexOf('\t') + 1)).getBytes(StandardCharsets.UTF_8));
	}

	private static Map<String, byte[]> folder(Path root) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		if (!Files.isDirectory(root)) return files;
		try (Stream<Path> paths = Files.walk(root)) {
			for (Path path : paths.filter(Files::isRegularFile).toList()) {
				files.put(root.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
			}
		}
		return files;
	}

	/** The members our mixins add to the game's classes, by class, as {@code ClassIndex} takes them. */
	static Map<String, Object> additions(Map<String, byte[]> ours) {
		Map<String, TreeSet<String>> additions = new TreeMap<>();
		ours.forEach((path, data) -> {
			if (!path.endsWith(".class") || !OurMixins.isMixin(read(data))) return;
			Additions.of(path.substring(0, path.length() - ".class".length()), data).forEach((target, members) -> {
				if (!members.isEmpty()) additions.computeIfAbsent(target, key -> new TreeSet<>()).addAll(members);
			});
		});
		Map<String, Object> json = new LinkedHashMap<>();
		additions.forEach((target, members) -> json.put(target, List.copyOf(members)));
		return json;
	}

	/** The generated members, and those the generator leaves to our own code: the checks of mods go by the additions. */
	static void requireListed(Map<String, Object> listing, Map<String, Object> additions, Map<String, byte[]> ours) {
		List<String> missing = new ArrayList<>();
		Map<String, List<String>> wanted = ByHand.of(listing);
		for (Object one : (List<?>) listing.get("classes")) {
			Map<?, ?> generated = (Map<?, ?>) one;
			for (String kind : List.of("methods", "fields", "constructors")) {
				for (Object key : (List<?>) generated.get(kind)) {
					String[] member = String.valueOf(key).split("#", 2);
					wanted.computeIfAbsent(member[0], target -> new ArrayList<>()).add(member[1]);
				}
			}
		}
		wanted.forEach((target, members) -> {
			Set<Object> there = new HashSet<>(additions.get(target) instanceof List<?> list ? list : List.of());
			byte[] carrier = ours.get(AddedConstructors.carrier(target) + ".class");
			if (carrier != null) read(carrier).methods.forEach(method -> there.add(method.name + method.desc));
			members.stream().filter(member -> !there.contains(member)).forEach(member -> missing.add(target + "#" + member));
		});
		if (!missing.isEmpty()) throw new IllegalStateException("Nothing of ours adds " + missing);
	}

	private static ClassNode read(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
		return node;
	}

	static Map<String, byte[]> merge(Map<String, byte[]> ours, List<Map<String, byte[]>> jars, Rules rules) {
		Map<String, byte[]> result = new TreeMap<>(ours);
		Map<String, TreeSet<String>> services = new TreeMap<>();
		for (Map<String, byte[]> jar : jars) {
			jar.forEach((name, data) -> {
				if (rules.drops(name)) return;
				if (name.startsWith(SERVICES)) {
					new String(data, StandardCharsets.UTF_8).lines().map(line -> line.replaceAll("#.*", "").trim()).filter(line -> !line.isEmpty())
							.forEach(line -> services.computeIfAbsent(name, key -> new TreeSet<>()).add(line));
				} else if (!result.containsKey(name)) {
					result.put(name, name.endsWith(".class") ? redirect(data, rules) : data);
				} else if (!ours.containsKey(name)) {
					throw new IllegalStateException("Two of the platform's jars have " + name);
				}
			});
		}
		services.forEach((name, lines) -> result.put(name, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8)));
		rules.requireAllUsed();
		return result;
	}

	private static byte[] redirect(byte[] data, Rules rules) {
		ClassReader reader = new ClassReader(data);
		boolean[] changed = {false};
		ClassWriter writer = new ClassWriter(reader, 0);
		reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
					@Override
					public void visitMethodInsn(int opcode, String owner, String called, String desc, boolean isInterface) {
						Rules.Redirect redirect = opcode == Opcodes.INVOKESPECIAL ? null : rules.redirect(owner, called, desc);
						if (redirect == null) {
							super.visitMethodInsn(opcode, owner, called, desc, isInterface);
							return;
						}
						changed[0] = true;
						String to = opcode == Opcodes.INVOKESTATIC ? desc : "(L" + owner + ";" + desc.substring(1);
						super.visitMethodInsn(Opcodes.INVOKESTATIC, redirect.owner(), redirect.name(), to, false);
					}
				};
			}
		}, 0);
		return changed[0] ? writer.toByteArray() : data;
	}
}
