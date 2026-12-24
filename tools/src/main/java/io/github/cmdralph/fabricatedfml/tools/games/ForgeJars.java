package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.forge.ForgePasses;
import io.github.cmdralph.fabricatedfml.core.forge.RefusedClassException;
import io.github.cmdralph.fabricatedfml.core.forge.Side;
import io.github.cmdralph.fabricatedfml.core.forge.WrongSideException;
import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Forge's own jars as they are to run: renamed, and with the changes that Forge's launch plugins and EventBus make to
 * classes while they load, for each side. A jar that neither changes is used as Forge publishes it, and isn't written.
 */
final class ForgeJars {
	private static final String TRANSFORMER = "META-INF/accesstransformer.cfg";

	/** The files of one jar. */
	private record Jar(String name, Map<String, byte[]> files, boolean isRenamed) {
	}

	private ForgeJars() {
	}

	/**
	 * Writes {@code out/<side>/<jar>} for each jar that changes.
	 *
	 * @param jars     Forge's universal jar and the others of its installation
	 * @param original what is above the classes of the game and of these jars, by the names that Forge's code uses
	 * @param game     the patched game as renamed
	 * @return the classes that were written, by side and entry
	 */
	static Map<Side, Map<String, byte[]>> write(List<Path> jars, Names names, Names.Supertypes original, Map<String, byte[]> game, Path out)
			throws IOException {
		Files.createDirectories(out);
		List<Jar> renamed = new ArrayList<>();
		Hierarchy hierarchy = new Hierarchy().add(game);
		for (Path jar : jars) {
			Path temporary = Files.createTempFile(out, "forge", ".jar");
			try {
				List<String> transformers = Jars.read(List.of(jar)).containsKey(TRANSFORMER) ? List.of(TRANSFORMER) : List.of();
				Jarred.rename(jar, temporary, names, original, transformers);
				Map<String, byte[]> files = Jars.read(List.of(temporary));
				renamed.add(new Jar(jar.getFileName().toString(), files, renames(Jars.read(List.of(jar)), files, names)));
				hierarchy.add(files);
			} finally {
				Files.delete(temporary);
			}
		}

		Map<Side, Map<String, byte[]>> written = new LinkedHashMap<>();
		for (Side side : Side.values()) {
			ForgePasses passes = new ForgePasses(side, hierarchy);
			Path folder = Files.createDirectories(out.resolve(side.name().toLowerCase(Locale.ROOT)));
			Map<String, byte[]> classes = new TreeMap<>();
			for (Jar jar : renamed) {
				Map<String, byte[]> files = new LinkedHashMap<>(jar.files());
				boolean changed = pass(passes, files);
				if (!jar.isRenamed() && !changed) continue;
				DeterministicJarWriter.write(folder.resolve(jar.name()), files);
				files.forEach((entry, data) -> {
					if (entry.endsWith(".class")) classes.put(entry, data);
				});
			}
			written.put(side, classes);
		}
		return written;
	}

	/** Whether renaming changed a class: that is, whether the jar names the game. */
	private static boolean renames(Map<String, byte[]> before, Map<String, byte[]> after, Names names) {
		for (Map.Entry<String, byte[]> file : before.entrySet()) {
			if (!file.getKey().endsWith(".class")) continue;
			// Written again in the same way, with every name as it is.
			ClassWriter writer = new ClassWriter(0);
			new ClassReader(file.getValue()).accept(new ClassRemapper(Opcodes.ASM9, writer, new Remapper(Opcodes.ASM9) {
			}) {
			}, 0);
			if (!Arrays.equals(writer.toByteArray(), after.get(file.getKey()))) return true;
		}
		return false;
	}

	private static boolean pass(ForgePasses passes, Map<String, byte[]> files) throws GameException {
		boolean changed = false;
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			if (!file.getKey().endsWith(".class")) continue;
			try {
				byte[] data = passes.apply(file.getValue());
				changed |= data != file.getValue();
				file.setValue(data);
			} catch (RefusedClassException | WrongSideException e) {
				throw new GameException("A class of Forge's own can't be used: " + e.getMessage(), e);
			}
		}
		return changed;
	}
}
