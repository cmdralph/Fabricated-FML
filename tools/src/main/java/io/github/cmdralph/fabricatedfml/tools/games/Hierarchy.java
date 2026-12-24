package io.github.cmdralph.fabricatedfml.tools.games;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/** What is above each class of some jars, by the names that those use. */
final class Hierarchy implements Names.Supertypes {
	private final Map<String, List<String>> above = new HashMap<>();

	/** Adds the classes among the files of a jar; a class that is there already stays. */
	Hierarchy add(Map<String, byte[]> files) throws GameException {
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			if (!file.getKey().endsWith(".class")) continue;
			try {
				ClassReader reader = new ClassReader(file.getValue());
				List<String> types = new ArrayList<>(List.of(reader.getInterfaces()));
				if (reader.getSuperName() != null) types.add(0, reader.getSuperName());
				above.putIfAbsent(reader.getClassName(), types);
			} catch (RuntimeException e) {
				throw new GameException("No class file: " + file.getKey() + " (" + e + ")", e);
			}
		}
		return this;
	}

	@Override
	public List<String> of(String type) {
		return above.getOrDefault(type, List.of());
	}
}
