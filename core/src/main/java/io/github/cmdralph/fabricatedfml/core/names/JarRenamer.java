package io.github.cmdralph.fabricatedfml.core.names;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * Writes a Forge jar once more with the names of the game that Fabric Loader runs: its classes, mixin refmaps and access
 * transformers. A signature would no longer fit, so it is left out; every other file is copied as it is. Jars inside the
 * jar are among those, to be renamed by themselves. Nothing of the jar is loaded or run.
 */
public final class JarRenamer {
	private static final String CLASS = ".class";
	private static final String VERSIONS = "META-INF/versions/";
	/** The refmap of a config that names none. */
	private static final String REFMAP = "mixin.refmap.json";
	/** The characters of all folders' names, which the writer of a jar keeps: a real one needs a few million. */
	private static final long MAX_FOLDERS = 64L << 20;
	/** As much as the report says of why it doubts an entry. */
	private static final int MAX_REASON = 500;

	/**
	 * What a renamed jar depends on and lacks.
	 *
	 * @param outside   the classes that aren't the jar's whose supertypes were asked for, by the names that it uses: it has to
	 *                  be written again when one of them changes
	 * @param unrenamed the entries that stay as they are because they can't be read, each with why
	 * @param doubtful  the entries that are renamed and in which something may not be found when the game runs, each with the
	 *                  first such thing
	 */
	public record Report(Set<String> outside, Map<String, String> unrenamed, Map<String, String> doubtful) {
	}

	/** A change that is made to each renamed class before it is written. */
	@FunctionalInterface
	public interface ClassStep {
		/** @return the class to write, {@code data} itself where it stays, or null to leave it out */
		byte[] apply(String entry, byte[] data);
	}

	private final SafeArchive jar;
	private final Names names;
	private final Names.Supertypes others;
	/** For each class of the jar, what is above it. */
	private final Map<String, List<String>> own = new HashMap<>();
	private final Map<String, MixinShape> mixins = new HashMap<>();
	/** By mixin class, from all refmaps. */
	private final Map<String, Map<String, String>> references = new HashMap<>();
	private final Set<String> refmaps = new HashSet<>();
	private final Set<String> outside = new TreeSet<>();
	private final Map<String, String> unrenamed = new TreeMap<>();
	private final Map<String, String> doubtful = new TreeMap<>();
	private final Map<String, byte[]> files = new LinkedHashMap<>();
	private final ClassRenamer renamer;
	private final ClassStep step;

	private JarRenamer(SafeArchive jar, Names names, Names.Supertypes others, ClassStep step) {
		this.jar = jar;
		this.names = names;
		this.others = others;
		this.step = step;
		this.renamer = new ClassRenamer(names, this::above, this::prefix);
	}

	/**
	 * Writes {@code jar}, renamed, to {@code out}. The same jar, table and supertypes give the same bytes.
	 *
	 * @param supertypes          knows the classes that the jar doesn't have itself: the game's and those of other jars
	 * @param mixinConfigs        the entries that are mixin configs, which say what the refmaps are
	 * @param accessTransformers  the entries that are access transformers
	 * @throws ArchiveException where the jar is to be refused
	 */
	public static Report rename(SafeArchive jar, Path out, Names names, Names.Supertypes supertypes, Collection<String> mixinConfigs,
			Collection<String> accessTransformers) throws IOException {
		JarRenamer run = renamed(jar, names, supertypes, mixinConfigs, accessTransformers, (entry, data) -> data);
		// The file is made only once the jar isn't refused.
		try (OutputStream file = Files.newOutputStream(out)) {
			run.write(file);
		}
		return run.report();
	}

	/**
	 * The same, written to a stream, with {@code step} made on each class that could be renamed. It is told the class's entry
	 * in the copy. Nothing is written before every entry has been looked at.
	 */
	public static Report rename(SafeArchive jar, OutputStream out, Names names, Names.Supertypes supertypes, Collection<String> mixinConfigs,
			Collection<String> accessTransformers, ClassStep step) throws IOException {
		JarRenamer run = renamed(jar, names, supertypes, mixinConfigs, accessTransformers, step);
		run.write(out);
		return run.report();
	}

	/** Makes all entries of the copy, which is then to be written. */
	private static JarRenamer renamed(SafeArchive jar, Names names, Names.Supertypes supertypes, Collection<String> mixinConfigs,
			Collection<String> accessTransformers, ClassStep step) throws IOException {
		JarRenamer run = new JarRenamer(jar, names, supertypes, step);
		for (String config : mixinConfigs) run.refmap(config);
		// The classes as Java loads them here, those that are only for its version among them.
		for (String entry : jar.classEntryNames()) run.survey(entry);
		Set<String> transformers = Set.copyOf(accessTransformers);
		for (String entry : jar.entryNames()) {
			if (!entry.endsWith("/") && !Unsigned.isSignature(entry)) run.entry(entry, transformers.contains(entry));
		}
		run.checkFolders();
		return run;
	}

	private Report report() {
		return new Report(outside, unrenamed, doubtful);
	}

	/** Reads the refmap of a mixin config. One that can't be read is Mixin's to complain about. */
	private void refmap(String config) throws IOException {
		byte[] data = jar.read(config);
		if (data == null) return;
		String path = config;
		try {
			Object named = Json.parseObject(new String(data, StandardCharsets.UTF_8)).get("refmap");
			path = named instanceof String text && !text.isEmpty() ? text : REFMAP;
			byte[] refmap = jar.read(path);
			if (refmap == null) return;
			Refmaps.read(refmap, references);
			refmaps.add(path);
		} catch (JsonException e) {
			unrenamed.put(path, "it can't be read: " + e.getMessage());
		}
	}

	/** Notes what is above a class, which members of it and of its subclasses are looked up through. */
	private void survey(String entry) throws IOException {
		Fence.check();
		String name = entry.substring(0, entry.length() - CLASS.length());
		byte[] data = jar.read(entry);
		ClassNode node = source(data).readNode(name, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		if (node == null) return;
		MixinShape mixin = MixinShape.read(node, references.getOrDefault(name, Map.of()));
		if (mixin != null) {
			mixins.put(name, mixin);
			own.put(name, mixin.above());
		} else {
			List<String> above = new ArrayList<>(node.interfaces);
			if (node.superName != null) above.add(0, node.superName);
			own.put(name, above);
		}
	}

	private static ClassBytesSource source(byte[] data) {
		return name -> data;
	}

	/** The supertypes of a class: the jar's own, or else what the caller knows. */
	private List<String> above(String type) {
		// A search through them may be long.
		Fence.check();
		List<String> above = own.get(type);
		if (above != null) return above;
		outside.add(type);
		return others.of(type);
	}

	/** The prefix of a shadow, which a mixin may have from the mixin that it extends. */
	private String prefix(String owner, String name, String descriptor) {
		Set<String> seen = new HashSet<>();
		Deque<String> left = new ArrayDeque<>(List.of(owner));
		while (!left.isEmpty()) {
			Fence.check();
			MixinShape mixin = mixins.get(left.pop());
			if (mixin == null) continue;
			String prefix = mixin.prefixes().get(name + descriptor);
			if (prefix != null) return prefix;
			for (String above : mixin.above()) {
				if (seen.add(above)) left.add(above);
			}
		}
		return "";
	}

	private void entry(String entry, boolean isAccessTransformer) throws IOException {
		byte[] data = jar.read(entry);
		if (entry.endsWith(CLASS)) {
			renameClass(entry, data);
		} else if (entry.equalsIgnoreCase(JarFile.MANIFEST_NAME)) {
			put(entry, Unsigned.manifest(data));
		} else if (isAccessTransformer) {
			// One byte is one character, so nothing but the names changes.
			String text = new String(data, StandardCharsets.ISO_8859_1);
			put(entry, AccessTransformerNames.rename(text, names, this::above).getBytes(StandardCharsets.ISO_8859_1));
		} else if (refmaps.contains(entry)) {
			try {
				put(entry, Refmaps.rename(data, new Selectors(names, this::above)));
			} catch (JsonException e) {
				throw new ArchiveException("Its " + entry + " can't be read: " + e.getMessage(), e);
			}
		} else {
			put(entry, data);
		}
	}

	/** A class named like one of the game's moves to that one's new name. */
	private void renameClass(String entry, byte[] data) throws ArchiveException {
		Fence.check();
		int start = 0;
		if (entry.startsWith(VERSIONS) && entry.indexOf('/', VERSIONS.length()) > 0) start = entry.indexOf('/', VERSIONS.length()) + 1;
		String name = entry.substring(start, entry.length() - CLASS.length());
		byte[] renamed = null;
		String problem = "it can't be read";
		ClassWriter writer = new ClassWriter(0);
		Members members = new Members(writer);
		try {
			if (visit(entry, name, data, renamer.renaming(members, why -> doubt(entry, why)))) {
				if (members.isTwice) problem = "two of its members would have the same name and descriptor";
				else renamed = writer.toByteArray();
			}
		} catch (RuntimeException | StackOverflowError e) {
			// What ASM and the table throw for a class that is broken or made to be.
		}
		if (renamed == null) {
			unrenamed.put(entry, problem);
			put(entry, data);
		} else {
			String written = entry.substring(0, start) + names.type(name) + CLASS;
			byte[] stepped = step.apply(written, renamed);
			if (stepped != null) put(written, stepped);
		}
	}

	/** Sends the class through {@code renaming}; false where it can't be read. */
	private boolean visit(String entry, String name, byte[] data, ClassVisitor renaming) {
		ClassBytesSource source = source(data);
		if (!mixins.containsKey(name)) return source.visit(name, renaming, 0);
		ClassNode node = source.readNode(name, 0);
		if (node == null || !name.equals(node.name)) return false;
		MixinAnnotations.rename(node, names, this::above, references.getOrDefault(name, Map.of()), why -> doubt(entry, why));
		node.accept(renaming);
		return true;
	}

	/** Notes why something of an entry is doubted. A name of the mod's goes into the player's report. */
	private void doubt(String entry, String why) {
		doubtful.putIfAbsent(entry, Lines.clean(why, MAX_REASON));
	}

	private void write(OutputStream out) throws IOException {
		// A jar is written in many small pieces, byte by byte for its headers: unbuffered, that takes most of the time.
		OutputStream buffered = new BufferedOutputStream(out, 1 << 16);
		DeterministicJarWriter.write(buffered, files);
		buffered.flush();
	}

	private void put(String entry, byte[] data) throws ArchiveException {
		if (files.put(entry, data) != null) throw new ArchiveException("Two of its entries would be " + entry);
	}

	private void checkFolders() throws ArchiveException {
		long folders = 0;
		for (String entry : files.keySet()) {
			for (int slash = entry.indexOf('/'); slash >= 0; slash = entry.indexOf('/', slash + 1)) folders += slash;
			if (folders > MAX_FOLDERS) throw new ArchiveException("Its folders are nested too deeply");
		}
	}

	/** Notes whether a class gets two members that the JVM can't tell apart. */
	private static final class Members extends ClassVisitor {
		private final Set<String> seen = new HashSet<>();
		private boolean isTwice;

		private Members(ClassVisitor next) {
			super(Opcodes.ASM9, next);
		}

		@Override
		public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
			isTwice |= !seen.add(name + ':' + descriptor);
			return super.visitField(access, name, descriptor, signature, value);
		}

		@Override
		public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
			isTwice |= !seen.add(name + descriptor);
			return super.visitMethod(access, name, descriptor, signature, exceptions);
		}
	}
}
