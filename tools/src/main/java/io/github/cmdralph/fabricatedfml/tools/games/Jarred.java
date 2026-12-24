package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.names.JarRenamer;
import io.github.cmdralph.fabricatedfml.core.names.Names;

/** Gives a jar the names of the game as a Forge mod's is given them, by core's renamer, which reads from a file. */
final class Jarred {
	private Jarred() {
	}

	/**
	 * Writes {@code in}, renamed, to {@code out}. A class that can't be renamed stops the build: the game and Forge's jars
	 * have to be whole.
	 *
	 * @param accessTransformers the entries of {@code in} that are access transformers
	 */
	static void rename(Path in, Path out, Names names, Names.Supertypes others, List<String> accessTransformers) throws IOException {
		try (SafeArchive archive = SafeArchive.open(in, ArchiveLimits.DEFAULTS)) {
			JarRenamer.Report report = JarRenamer.rename(archive, out, names, others, List.of(), accessTransformers);
			if (!report.unrenamed().isEmpty()) throw new GameException("Not all of " + in + " can be renamed: " + report.unrenamed());
		} catch (ArchiveException e) {
			throw new GameException(in + " is refused: " + e.getMessage(), e);
		}
	}

	/** The same for files that are in memory, which are written beside {@code out} first. */
	static void rename(Map<String, byte[]> files, Path out, Names names, Names.Supertypes others) throws IOException {
		Path whole = Files.createTempFile(out.toAbsolutePath().getParent(), "whole", ".jar");
		try {
			DeterministicJarWriter.write(whole, files);
			rename(whole, out, names, others, List.of());
		} finally {
			Files.deleteIfExists(whole);
		}
	}

	/**
	 * Gives the record components of the game their names. Core's renamer leaves them as they are, so that the game would
	 * have SRG names for components whose fields and accessors have Intermediary's.
	 *
	 * @param files the game with SRG names, by entry, which is changed
	 */
	static void renameComponents(Map<String, byte[]> files, Names names, Names.Supertypes supertypes) {
		Remapper components = new Remapper(Opcodes.ASM9) {
			@Override
			public String mapRecordComponentName(String owner, String name, String descriptor) {
				return names.field(owner, name, supertypes);
			}
		};
		files.replaceAll((entry, data) -> {
			if (!entry.endsWith(".class") || !isRecord(data)) return data;
			ClassWriter writer = new ClassWriter(0);
			new ClassReader(data).accept(new ClassRemapper(Opcodes.ASM9, writer, components) {
			}, 0);
			return writer.toByteArray();
		});
	}

	private static boolean isRecord(byte[] data) {
		return "java/lang/Record".equals(new ClassReader(data).getSuperName());
	}
}
