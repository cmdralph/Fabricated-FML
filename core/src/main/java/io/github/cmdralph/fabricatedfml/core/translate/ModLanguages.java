package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.metadata.VersionMemory;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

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
	private static final String PACKAGE_VERSION = "java/lang/Package.getImplementationVersion()Ljava/lang/String;";
	/** What leads to the lookup of a version, and from its result to the text. */
	private static final Set<String> STEPS = Set.of("getClass()Ljava/lang/Class;", "getPackage()Ljava/lang/Package;",
			"orElse(Ljava/lang/Object;)Ljava/lang/Object;", "ofNullable(Ljava/lang/Object;)Ljava/util/Optional;",
			"requireNonNull(Ljava/lang/Object;)Ljava/lang/Object;");
	/** For all that one jar in the mods folder bundles, at any depth: real ones bring one or two languages of a few KB. */
	private static final int MAX_LANGUAGES = 64;
	private static final long MAX_READ = 16 << 20;
	/** What reading a class costs at least, however small it is. */
	private static final int MIN_READ = 4 << 10;
	private static final String TOO_MUCH = "telling its mod languages apart takes too much";

	/** A language a jar brings, and the class that is it. */
	record Provided(String name, String version, String provider) {
	}

	/** @param bundled how a jar bundles it; null for one in the mods folder */
	record Offer(Discovery.Language language, NestedJars.Found<Discovery.Library> bundled) {
		/** The name of the jar in the mods folder that brings it. */
		String owner() {
			return bundled == null ? language.source() : bundled.owner();
		}

		/** The mod that brings it, without which it isn't there; null where no mod does. */
		Candidate parent() {
			return bundled == null ? null : bundled.handle().parent();
		}
	}

	/**
	 * One language of each name, and what there is to say about the others.
	 *
	 * @param missing why a name that a jar brings has none, by the name
	 */
	record Choice(List<Discovery.Language> languages, List<String> warnings, Map<String, String> missing) {
	}

	private ModLanguages() {
	}

	/** What may still be spent on the languages of one jar in the mods folder. */
	static final class Allowance {
		private int languages = MAX_LANGUAGES;
		private long read = MAX_READ;

		private void language() throws ArchiveException {
			if (--languages < 0) throw broken(TOO_MUCH);
		}

		private void read(long bytes) throws ArchiveException {
			read -= Math.max(bytes, MIN_READ);
			if (read < 0) throw broken(TOO_MUCH);
		}
	}

	/**
	 * The languages a jar brings; none when it lists none.
	 *
	 * @param platform   says which interface makes a class a language, and how one's version is told
	 * @param jarVersion the version its manifest gives, or null
	 * @throws ArchiveException with the reason, where one can't be told without running it
	 */
	static List<Provided> read(SafeArchive archive, Platform platform, String jarVersion, Allowance allowance) throws ArchiveException {
		String service = platform.languageService();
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
		Manifest manifest = platform.dialect().languagesSayTheirVersion() ? null : manifest(archive);
		List<Provided> provided = new ArrayList<>(classes.size());
		for (String type : classes) {
			allowance.language();
			provided.add(provided(new Jar(archive, allowance), platform, type, jarVersion, manifest));
		}
		return provided;
	}

	/** The whole manifest, whose sections name the versions of packages; opening the jar saw what it costs Java. */
	private static Manifest manifest(SafeArchive archive) throws ArchiveException {
		byte[] data = archive.read(JarFile.MANIFEST_NAME);
		try {
			return data == null ? new Manifest() : new Manifest(new ByteArrayInputStream(data));
		} catch (IOException e) {
			throw broken("its manifest can't be read");
		}
	}

	/** The classes of a jar, read for no more than what tells a language apart, each counted as it is read. */
	private record Jar(SafeArchive archive, Allowance allowance) {
		/** Null where the jar doesn't have the class or it can't be read. */
		Outline outline(String name, boolean withCode) throws ArchiveException {
			Fence.check();
			long size = archive.declaredSize(name + SUFFIX);
			if (size < 0) return null;
			allowance.read(size);
			Outline outline = new Outline();
			int options = ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES | (withCode ? 0 : ClassReader.SKIP_CODE);
			ClassBytesSource source = one -> archive.read(one + SUFFIX, ClassBytesSource.MAX_PARSED);
			return source.visit(name, outline, options) ? outline : null;
		}
	}

	/** A class's names, and the two methods that say what language it is. */
	private static final class Outline extends ClassVisitor {
		private int access;
		private final List<String> above = new ArrayList<>();
		private String superName;
		private boolean hasConstructor;
		/** The first method of each name that could give a text, by its name. */
		private final Map<String, MethodNode> methods = new HashMap<>();

		Outline() {
			super(Opcodes.ASM9);
		}

		@Override
		public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
			this.access = access;
			this.superName = superName;
			if (interfaces != null) above.addAll(Arrays.asList(interfaces));
			if (superName != null) above.add(superName);
		}

		@Override
		public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
			if (name.equals("<init>") && descriptor.equals("()V") && (access & Opcodes.ACC_PUBLIC) != 0) hasConstructor = true;
			if ((access & Opcodes.ACC_STATIC) != 0 || !descriptor.equals("()Ljava/lang/String;") || !name.equals("name") && !name.equals("version")
					|| methods.containsKey(name)) return null;
			MethodNode method = new MethodNode(access, name, descriptor, null, null);
			methods.put(name, method);
			return method;
		}

		boolean isConstructible() {
			return hasConstructor && (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0 && (access & Opcodes.ACC_PUBLIC) != 0;
		}
	}

	/** @param manifest the jar's, where the platform takes a language's version from that and not from the class */
	private static Provided provided(Jar jar, Platform platform, String type, String jarVersion, Manifest manifest) throws ArchiveException {
		Outline outline = jar.outline(type.replace('.', '/'), true);
		if (outline == null) throw broken(type + " isn't in it or can't be read");
		if (!outline.isConstructible()) throw broken(type + " is no class that can be made");
		if (!mayBe(jar, outline, platform.languageService().replace('.', '/'), type)) throw broken(type + " is none");
		MethodNode named = declaring(jar, outline, "name").methods.get("name");
		String name = named == null ? null : text(named);
		if (name == null || name.isBlank() || name.length() > MAX_NAME) {
			throw broken(type + " doesn't give its name in a way that can be read without running it");
		}
		String version = manifest == null ? ownVersion(jar, platform, outline, type, jarVersion) : platform.languageVersion(manifest, type);
		if (version == null || version.isBlank() || version.length() > MAX_VERSION) throw broken(name + " names no version");
		return new Provided(name, version, type);
	}

	/** What the class's {@code version()} gives, as far as that shows without running it. */
	private static String ownVersion(Jar jar, Platform platform, Outline outline, String type, String jarVersion) throws ArchiveException {
		Outline versioned = declaring(jar, outline, "version");
		MethodNode own = versioned.methods.get("version");
		String version = own == null ? null : text(own);
		if (version != null) return version;
		boolean fromManifest = own == null ? platform.languageBase().equals(versioned.superName) : takesManifest(own, platform.versionLookup());
		if (!fromManifest) throw broken(type + " doesn't give its version in a way that can be read without running it");
		return jarVersion;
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

	/** Whether the class implements the service; one that reaches it through another jar is taken to. */
	private static boolean mayBe(Jar jar, Outline outline, String service, String type) throws ArchiveException {
		Deque<String> open = new ArrayDeque<>(outline.above);
		Set<String> seen = new HashSet<>();
		while (!open.isEmpty()) {
			String name = open.remove();
			if (name.equals(service)) return true;
			if (name.startsWith("java/") || !seen.add(name)) continue;
			if (seen.size() > MAX_SUPERTYPES) throw broken(type + " has more supertypes than can be followed");
			Outline found = jar.outline(name, false);
			if (found == null) return true;
			open.addAll(found.above);
		}
		return false;
	}

	/**
	 * The class that has the method a call on this one runs, as far as the jar holds the classes above it; the highest of
	 * those when none has it.
	 */
	private static Outline declaring(Jar jar, Outline outline, String method) throws ArchiveException {
		Outline type = outline;
		for (int depth = 0; depth < MAX_SUPERTYPES && !type.methods.containsKey(method) && type.superName != null; depth++) {
			Outline above = jar.outline(type.superName, true);
			if (above == null) break;
			type = above;
		}
		return type;
	}

	/** What a method returns when it is one text written into it, or null. */
	private static String text(MethodNode method) {
		List<AbstractInsnNode> code = new ArrayList<>(2);
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() < 0) continue;
			if (code.size() == 2) return null;
			code.add(insn);
		}
		return code.size() == 2 && code.get(0) instanceof LdcInsnNode ldc && ldc.cst instanceof String text
				&& code.get(1).getOpcode() == Opcodes.ARETURN ? text : null;
	}

	/**
	 * Whether all a method does is look the version up in its jar's manifest, as the platform's own loaders do, with no
	 * more than a text for a jar that names none. What it calls besides gives nothing back.
	 */
	private static boolean takesManifest(MethodNode method, String lookup) {
		boolean looksUp = false;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) {
				String called = call.owner + "." + call.name + call.desc;
				if (called.equals(lookup) || called.equals(PACKAGE_VERSION)) looksUp = true;
				else if (!STEPS.contains(call.name + call.desc) && (!call.desc.endsWith(")V") || call.name.equals("<init>"))) return false;
			} else if (insn instanceof FieldInsnNode || insn instanceof InvokeDynamicInsnNode) {
				return false;
			}
		}
		return looksUp;
	}

	/** The packages of a jar's classes, as Java names them. */
	static List<String> packages(SafeArchive archive) {
		return archive.classEntryNames().stream().filter(name -> name.indexOf('/') > 0 && !name.startsWith("META-INF/"))
				.map(name -> name.substring(0, name.lastIndexOf('/')).replace('/', '.')).distinct().sorted().toList();
	}

	/**
	 * Of the offers of each name, the newest; of equally new ones, one in the mods folder.
	 *
	 * <p>A jar is on the class path as a whole. So one of which a language is replaced by another jar's isn't used at all:
	 * its class might be the one that runs, though the other's was checked.
	 *
	 * @param offers  those of jars in the mods folder and of the copies of bundled libraries that are used
	 * @param builtIn the names the platform has itself, which no jar replaces
	 * @param memory  of earlier choices among the same offers
	 */
	static Choice choose(List<Offer> offers, Set<String> builtIn, VersionMemory memory) {
		List<String> warnings = new ArrayList<>();
		List<Discovery.Language> left = new ArrayList<>(offers.stream()
				.sorted(Comparator.<Offer, Boolean>comparing(offer -> offer.bundled() != null).thenComparing(offer -> offer.language().source())
						.thenComparing(offer -> offer.language().jar()))
				.map(Offer::language)
				.toList());
		left.stream().filter(one -> builtIn.contains(one.name())).forEach(one -> warnings.add(one.source() + " brings the mod language " + one.name()
				+ ", which the platform has itself: that one is used"));
		left.removeIf(one -> builtIn.contains(one.name()));
		Map<String, String> missing = new TreeMap<>();
		while (true) {
			Map<String, Discovery.Language> best = newest(left, memory);
			// By jar: of each that is used for one name and replaced for another, one that is replaced.
			Set<Path> winning = best.values().stream().map(Discovery.Language::jar).collect(Collectors.toSet());
			Map<Path, Discovery.Language> partly = new LinkedHashMap<>();
			left.stream().filter(one -> winning.contains(one.jar()) && !best.get(one.name()).jar().equals(one.jar()))
					.forEach(one -> partly.putIfAbsent(one.jar(), one));
			if (partly.isEmpty()) {
				best.keySet().forEach(missing::remove);
				for (Discovery.Language one : left) {
					Discovery.Language winner = best.get(one.name());
					if (one.jar().equals(winner.jar())) continue;
					warnings.add("The mod language " + one.name() + " is in " + winner.source() + " (" + winner.version() + ", which is used) and in "
							+ one.source() + " (" + one.version() + ")");
				}
				return new Choice(List.copyOf(best.values()), warnings.stream().distinct().toList(), missing);
			}
			partly.forEach((jar, replaced) -> {
				String winner = best.get(replaced.name()).source();
				warnings.add(replaced.source() + " isn't used: of the mod languages it brings, " + winner + " replaces " + replaced.name()
						+ ", and it can't be used for the others alone");
				left.stream().filter(one -> one.jar().equals(jar)).forEach(one -> missing.putIfAbsent(one.name(),
						one.source() + " brings it, but also an older or other " + replaced.name() + " than " + winner + ", which is used"));
			});
			left.removeIf(one -> partly.containsKey(one.jar()));
		}
	}

	/** The newest of each name; of equals, the first. */
	private static Map<String, Discovery.Language> newest(List<Discovery.Language> offered, VersionMemory memory) {
		Map<String, Discovery.Language> newest = new TreeMap<>();
		for (Discovery.Language one : offered) {
			newest.merge(one.name(), one, (first, other) -> memory.of(one.name()).isNewer(other.version(), first.version()) ? other : first);
		}
		return newest;
	}
}
