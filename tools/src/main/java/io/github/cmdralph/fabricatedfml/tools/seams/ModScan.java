package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.mixin.References;
import io.github.cmdralph.fabricatedfml.core.names.JarRenamer;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery;
import io.github.cmdralph.fabricatedfml.core.translate.FileTriggers;
import io.github.cmdralph.fabricatedfml.core.translate.MixinConfigs;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * Reads mod jars, as bytes only. What is damaged is counted and left out. A jar with other names than the game's, as Forge's
 * are, is read from a copy with the game's.
 */
final class ModScan {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

	private final Game game;
	/** The files that make a jar one this build can't translate, with why. */
	private final Map<String, String> unsupported;
	/** A jar of which something couldn't be read, as {@code mod > path} for one inside a mod, and why. */
	record Skipped(String jar, String reason) {
	}

	final List<Skipped> skippedJars = new ArrayList<>();
	/** The classes and data files that couldn't be read, as {@code mod: what}. */
	final List<String> skippedClasses = new ArrayList<>();
	final List<String> skippedFiles = new ArrayList<>();

	ModScan(Game game, Map<String, String> unsupported) {
		this.game = game;
		this.unsupported = unsupported;
	}

	ModFacts scan(Path jar) throws IOException {
		ModFacts facts = new ModFacts(jar.getFileName().toString());
		Path scratch = Files.createTempDirectory("ffml-seams");
		try {
			scan(jar, facts.name(), facts, scratch, 0);
		} finally {
			try (var files = Files.list(scratch)) {
				for (Path file : files.toList()) Files.delete(file);
			}
			Files.delete(scratch);
		}
		return facts;
	}

	private void scan(Path jar, String source, ModFacts facts, Path scratch, int depth) throws IOException {
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			unsupported.forEach((file, reason) -> {
				if (archive.contains(file)) facts.unsupported().add(reason);
			});
			Metadata metadata = metadata(archive, jar, source, facts);
			if (game.vocabulary.table() == null) {
				classes(archive, source, metadata, facts);
			} else {
				Path renamed = Files.createTempFile(scratch, "renamed", ".jar");
				rename(archive, renamed, metadata);
				try (SafeArchive copy = SafeArchive.open(renamed, ArchiveLimits.DEFAULTS)) {
					classes(copy, source, metadata, facts);
				}
			}
			data(archive, source, facts);
			String listed = archive.readText(NestedJars.METADATA_PATH);
			if (listed == null) return;
			for (NestedJar nested : NestedJars.parse(listed)) {
				String inner = source + " > " + nested.path();
				if (depth >= ArchiveLimits.DEFAULTS.maxNestingDepth()) {
					skip(inner, jar, "it is nested more than " + ArchiveLimits.DEFAULTS.maxNestingDepth() + " jars deep");
					continue;
				}
				Path copy = Files.createTempFile(scratch, "nested", ".jar");
				try (OutputStream out = Files.newOutputStream(copy)) {
					if (!archive.copy(nested.path(), out)) {
						skip(inner, jar, "it is listed but isn't there");
						continue;
					}
				} catch (ArchiveException e) {
					skip(inner, jar, e.getMessage());
					continue;
				}
				scan(copy, inner, facts, scratch, depth + 1);
			}
		} catch (ArchiveException | MetadataException e) {
			skip(source, jar, e.getMessage());
		}
	}

	/** Reads the classes of a jar that has the game's names. */
	private void classes(SafeArchive archive, String source, Metadata metadata, ModFacts facts) {
		References references = References.of(metadata.configs(), name -> file(archive, name));
		for (String entry : archive.classEntryNames()) {
			try {
				read(archive.read(entry), references, facts);
			} catch (ArchiveException | RuntimeException | StackOverflowError e) {
				skippedClasses.add(source + ": " + entry);
			}
		}
	}

	/**
	 * Writes a jar with the game's names, as a launch does. The names of its members are looked up through the game's
	 * classes and its own, not through other mods': what tells that a mod needs a hook is named by the platform, which
	 * leaves it as it is.
	 */
	private void rename(SafeArchive archive, Path out, Metadata metadata) throws IOException {
		io.github.cmdralph.fabricatedfml.core.names.Names table = game.vocabulary.table();
		JarRenamer.rename(archive, out, table, type -> {
			List<String> above = game.after.supertypes(table.type(type));
			return above == null ? List.of() : above.stream().map(table::original).toList();
		}, metadata.configs(), metadata.accessTransformers());
	}

	private void skip(String source, Path jar, String reason) {
		// A message can name where the jar lies on this machine, which the page must not.
		skippedJars.add(new Skipped(source, Lines.clean(reason.replace(jar.toString(), "the jar"), 300)));
	}

	/** What the jar's JSON files ask of the platform. */
	private void data(SafeArchive archive, String source, ModFacts facts) {
		Set<String> hit = new TreeSet<>();
		game.vocabulary.search().collect(archive, hit, entry -> skippedFiles.add(source + ": " + entry));
		hit.forEach(trigger -> facts.data().add(trigger.substring(FileTriggers.PREFIX.length())));
	}

	/** A file of the jar, or null where it has none that can be read. */
	private static byte[] file(SafeArchive archive, String name) {
		try {
			return archive.read(name);
		} catch (ArchiveException e) {
			return null;
		}
	}

	/** What a jar's description lists of the entries that its classes are read with. */
	private record Metadata(List<String> configs, List<String> accessTransformers) {
	}

	/**
	 * Reads the jar's mods.toml as core does, to name the jars whose description it won't take, and the constants its mods
	 * add to enums.
	 *
	 * @return the mixin configs that the metadata and the manifest list, and the access transformers
	 */
	private Metadata metadata(SafeArchive archive, Path jar, String source, ModFacts facts) throws ArchiveException {
		List<String> configs = new ArrayList<>();
		MixinConfigs.ofLibrary(archive).forEach(config -> configs.add(config.config()));
		Metadata alone = new Metadata(configs, List.of());
		byte[] toml = archive.read(game.vocabulary.modsFile(), ModsTomlParser.MAX_LENGTH);
		if (toml == null) return alone;
		try {
			// The manifest gives a version that nothing here reads, and its mixin configs are read above.
			ModFile file = game.vocabulary.dialect().parse(new String(toml, StandardCharsets.UTF_8), null, archive::contains,
					game.vocabulary.versions());
			file.mixins().forEach(config -> configs.add(config.config()));
			Discovery.enumEntries(archive, file, problem -> skippedFiles.add(source + ": " + problem))
					.forEach(constant -> facts.marks().add(Seams.ENUM + constant.target()));
			return new Metadata(configs, file.accessTransformers());
		} catch (MetadataException e) {
			// The rest of the jar is still read.
			skip(source, jar, e.getMessage());
			return alone;
		}
	}

	private void read(byte[] bytes, References references, ModFacts facts) {
		Set<String> named = new HashSet<>();
		Remapper recorder = new Remapper(Opcodes.ASM9) {
			@Override
			public String map(String name) {
				named.add(name);
				return name;
			}
		};
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(new ClassRemapper(node, recorder), ClassReader.SKIP_FRAMES);
		named.remove(node.name);
		facts.named().addAll(named);
		List<String> supertypes = new ArrayList<>(node.interfaces);
		if (node.superName != null) supertypes.add(0, node.superName);
		facts.supertypes().putIfAbsent(node.name, supertypes);
		for (String target : mixinTargets(node, references)) {
			facts.mixins().add(target);
			if (target.startsWith(game.vocabulary.platform())) facts.marks().addAll(Seams.marks(target, node, references));
		}
		facts.used().addAll(supertypes);
		for (MethodNode method : node.methods) {
			if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && !method.name.startsWith("<")) {
				facts.methods().computeIfAbsent(method.name + method.desc, key -> new HashSet<>()).add(node.name);
			}
			if (!method.name.startsWith("<") && method.desc.endsWith(")V")) listened(Type.getMethodType(method.desc), facts);
			use(Type.getMethodType(method.desc), facts);
			method.instructions.forEach(insn -> read(insn, facts));
		}
	}

	/** The classes a mixin names as those it changes, as types or by name. */
	private static List<String> mixinTargets(ClassNode node, References references) {
		List<String> targets = new ArrayList<>();
		if (node.invisibleAnnotations == null) return targets;
		for (AnnotationNode annotation : node.invisibleAnnotations) {
			if (!annotation.desc.equals(MIXIN) || annotation.values == null) continue;
			for (int i = 0; i < annotation.values.size(); i += 2) {
				if (!(annotation.values.get(i + 1) instanceof List<?> values)) continue;
				for (Object value : values) {
					if (value instanceof Type type) targets.add(type.getInternalName());
					else if (value instanceof String name) targets.add(references.resolve(node.name, name).replace('.', '/'));
				}
			}
		}
		return targets;
	}

	private static void read(AbstractInsnNode insn, ModFacts facts) {
		if (insn instanceof MethodInsnNode call) {
			method(call.owner, call.name, call.desc, facts);
			facts.used().add(call.owner);
		} else if (insn instanceof FieldInsnNode field) {
			member(field.owner, field.name, facts);
			facts.used().add(field.owner);
		} else if (insn instanceof TypeInsnNode type) {
			facts.used().add(type.desc);
		} else if (insn instanceof LdcInsnNode constant && constant.cst instanceof Type type) {
			if (type.getSort() == Type.OBJECT) facts.listened().add(type.getInternalName());
			use(type, facts);
		} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
			if (dynamic.bsmArgs.length > 0 && dynamic.bsmArgs[0] instanceof Type type && type.getSort() == Type.METHOD) {
				facts.methods().computeIfAbsent(dynamic.name + type.getDescriptor(), key -> new HashSet<>())
						.add(Type.getReturnType(dynamic.desc).getInternalName());
			}
			for (Object argument : dynamic.bsmArgs) {
				if (argument instanceof Handle handle) {
					handle(handle, facts);
					facts.used().add(handle.getOwner());
					use(Type.getType(handle.getDesc()), facts);
				} else if (argument instanceof Type type && type.getSort() == Type.METHOD) {
					listened(type, facts);
				}
			}
		}
	}

	/** Adds the classes a type, or a method's descriptor, names. */
	private static void use(Type type, ModFacts facts) {
		if (type.getSort() == Type.METHOD) {
			for (Type argument : type.getArgumentTypes()) use(argument, facts);
			use(type.getReturnType(), facts);
		} else if (type.getSort() == Type.ARRAY) {
			use(type.getElementType(), facts);
		} else if (type.getSort() == Type.OBJECT) {
			facts.used().add(type.getInternalName());
		}
	}

	private static void handle(Handle handle, ModFacts facts) {
		// A field's handle has its type for a descriptor.
		if (handle.getDesc().startsWith("(")) method(handle.getOwner(), handle.getName(), handle.getDesc(), facts);
		else member(handle.getOwner(), handle.getName(), facts);
	}

	/** A method is kept by its name, and with its descriptor to tell one overload from another. */
	private static void method(String owner, String name, String desc, ModFacts facts) {
		member(owner, name, facts);
		member(owner, name + desc, facts);
	}

	private static void member(String owner, String name, ModFacts facts) {
		facts.members().computeIfAbsent(name, key -> new HashSet<>()).add(owner);
	}

	/** A listener takes its event last and returns nothing. */
	private static void listened(Type method, ModFacts facts) {
		Type[] arguments = method.getArgumentTypes();
		if (arguments.length == 0 || method.getReturnType() != Type.VOID_TYPE) return;
		Type last = arguments[arguments.length - 1];
		if (last.getSort() == Type.OBJECT) facts.listened().add(last.getInternalName());
	}
}
