package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;

/**
 * The mod languages that jars bring, as the platform's {@code ServiceLoader} would find them among its libraries, but
 * read from the bytes alone: the name and version of each, and which one is taken when several have the same name.
 */
final class ModLanguages {
	/** A jar's list of the languages it brings; real ones name one. */
	private static final int MAX_SERVICE_FILE = 16 << 10;
	private static final int MAX_PROVIDERS = 16;
	private static final int MAX_CLASS_NAME = 512;
	private static final int MAX_NAME = 64;
	private static final int MAX_VERSION = 128;
	/** More supertypes than any class has that isn't made to be walked for ever. */
	private static final int MAX_SUPERTYPES = 64;
	private static final String SUFFIX = ".class";

	/** A language a jar brings, and the class that is it. */
	record Provided(String name, String version, String provider) {
	}

	/** @param bundled how a jar bundles it; null for one in the mods folder */
	record Offer(Discovery.Language language, NestedJars.Found<Path> bundled) {
	}

	/** One language of each name, and what there is to say about the others. */
	record Choice(List<Discovery.Language> languages, List<String> warnings) {
	}

	private ModLanguages() {
	}

	/**
	 * The languages a jar brings; none when it lists none.
	 *
	 * @param service    the name of the interface that makes a class a language
	 * @param jarVersion the version its manifest gives, or null
	 * @throws ArchiveException with the reason, where one can't be told without running it
	 */
	static List<Provided> read(SafeArchive archive, String service, String jarVersion) throws ArchiveException {
		byte[] file = archive.read("META-INF/services/" + service, MAX_SERVICE_FILE);
		if (file == null) return List.of();
		Set<String> classes = new LinkedHashSet<>();
		for (String line : new String(file, StandardCharsets.UTF_8).split("\\R")) {
			int comment = line.indexOf('#');
			String name = (comment < 0 ? line : line.substring(0, comment)).strip();
			if (name.isEmpty()) continue;
			if (!isClassName(name)) throw broken("its list of them names what is no class");
			classes.add(name);
			if (classes.size() > MAX_PROVIDERS) throw broken("it lists more than " + MAX_PROVIDERS);
		}
		List<Provided> provided = new ArrayList<>(classes.size());
		for (String type : classes) provided.add(provided(archive, service.replace('.', '/'), type, jarVersion));
		return provided;
	}

	private static Provided provided(SafeArchive archive, String service, String type, String jarVersion) throws ArchiveException {
		ClassBytesSource jar = name -> archive.read(name + SUFFIX, ClassBytesSource.MAX_PARSED);
		ClassNode node = parse(jar, type.replace('.', '/'));
		if (node == null) throw broken(type + " isn't in it or can't be read");
		if (!isConstructible(node)) throw broken(type + " is no class that can be made");
		if (!mayBe(jar, node, service)) throw broken(type + " is none");
		String name = constant(jar, node, "name");
		if (name == null || name.isBlank() || name.length() > MAX_NAME) {
			throw broken(type + " doesn't give its name in a way that can be read without running it");
		}
		String version = constant(jar, node, "version");
		if (version == null) version = jarVersion;
		if (version == null || version.isBlank() || version.length() > MAX_VERSION) throw broken(name + " names no version");
		return new Provided(name, version, type);
	}

	private static ArchiveException broken(String problem) {
		return new ArchiveException("it brings a mod language that can't be used: " + problem);
	}

	private static boolean isClassName(String name) {
		if (name.length() > MAX_CLASS_NAME) return false;
		for (String part : name.split("\\.", -1)) {
			if (part.isEmpty() || !Character.isJavaIdentifierStart(part.charAt(0)) || !part.chars().allMatch(Character::isJavaIdentifierPart)) return false;
		}
		return true;
	}

	private static ClassNode parse(ClassBytesSource jar, String name) {
		return jar.readNode(name, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
	}

	private static boolean isConstructible(ClassNode node) {
		return (node.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0 && (node.access & Opcodes.ACC_PUBLIC) != 0 && node.methods.stream()
				.anyMatch(method -> method.name.equals("<init>") && method.desc.equals("()V") && (method.access & Opcodes.ACC_PUBLIC) != 0);
	}

	/** Whether the class implements the service; one that reaches it through another jar is taken to. */
	private static boolean mayBe(ClassBytesSource jar, ClassNode node, String service) {
		List<ClassNode> left = new ArrayList<>(List.of(node));
		Set<String> seen = new HashSet<>();
		while (!left.isEmpty() && seen.size() <= MAX_SUPERTYPES) {
			ClassNode type = left.remove(left.size() - 1);
			List<String> above = new ArrayList<>(type.interfaces);
			if (type.superName != null) above.add(type.superName);
			for (String name : above) {
				if (name.equals(service)) return true;
				if (name.startsWith("java/") || !seen.add(name)) continue;
				ClassNode found = parse(jar, name);
				if (found == null) return true;
				left.add(found);
			}
		}
		return false;
	}

	/** What a method without arguments returns, when it is one text written into it, here or in a class above in the jar. */
	private static String constant(ClassBytesSource jar, ClassNode node, String method) {
		ClassNode type = node;
		for (int depth = 0; type != null && depth <= MAX_SUPERTYPES; depth++) {
			for (MethodNode one : type.methods) {
				if (!one.name.equals(method) || !one.desc.equals("()Ljava/lang/String;") || (one.access & Opcodes.ACC_STATIC) != 0) continue;
				List<AbstractInsnNode> code = new ArrayList<>(2);
				for (AbstractInsnNode insn : one.instructions) {
					if (insn.getOpcode() < 0) continue;
					if (code.size() == 2) return null;
					code.add(insn);
				}
				return code.size() == 2 && code.get(0) instanceof LdcInsnNode ldc && ldc.cst instanceof String text
						&& code.get(1).getOpcode() == Opcodes.ARETURN ? text : null;
			}
			type = type.superName == null ? null : parse(jar, type.superName);
		}
		return null;
	}

	/** The packages of a jar's classes, as Java names them. */
	static List<String> packages(SafeArchive archive) {
		return archive.classEntryNames().stream().filter(name -> name.indexOf('/') > 0 && !name.startsWith("META-INF/"))
				.map(name -> name.substring(0, name.lastIndexOf('/')).replace('/', '.')).distinct().sorted().toList();
	}

	/**
	 * Of the offers of each name, the newest; of equally new ones, one in the mods folder. Of the copies of one library that
	 * jars bundle, only the one that would be on the class path counts.
	 *
	 * @param builtIn the names the platform has itself, which no jar replaces
	 */
	static Choice choose(List<Offer> offers, Set<String> builtIn) {
		List<String> warnings = new ArrayList<>();
		NestedJars.Selection<Path> copies = NestedJars.select(offers.stream().map(Offer::bundled).filter(one -> one != null).distinct().toList());
		copies.unmet().forEach(unmet -> warnings.add(unmet.reason()));
		Set<Path> used = copies.chosen().stream().map(NestedJars.Found::handle).collect(Collectors.toSet());
		Map<String, List<Discovery.Language>> byName = offers.stream()
				.filter(offer -> offer.bundled() == null || used.contains(offer.bundled().handle()))
				.sorted(Comparator.<Offer, Boolean>comparing(offer -> offer.bundled() != null).thenComparing(offer -> offer.language().source()))
				.map(Offer::language)
				.collect(Collectors.groupingBy(Discovery.Language::name, TreeMap::new, Collectors.toList()));
		List<Discovery.Language> chosen = new ArrayList<>();
		byName.forEach((name, all) -> {
			if (builtIn.contains(name)) {
				warnings.add(all.get(0).source() + " brings the mod language " + name + ", which the platform has itself: that one is used");
				return;
			}
			Discovery.Language best = all.get(0);
			for (Discovery.Language one : all) {
				if (Versions.compare(one.version(), best.version()) > 0) best = one;
			}
			chosen.add(best);
			for (Discovery.Language one : all) {
				if (one.jar().equals(best.jar())) continue;
				warnings.add("The mod language " + name + " is in " + best.source() + " (" + best.version() + ", which is used) and in "
						+ one.source() + " (" + one.version() + ")");
			}
		});
		return new Choice(chosen, warnings.stream().distinct().toList());
	}
}
