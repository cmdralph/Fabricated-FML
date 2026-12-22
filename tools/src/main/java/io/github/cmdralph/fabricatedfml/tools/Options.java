package io.github.cmdralph.fabricatedfml.tools;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A program's {@code --name value} arguments. */
public final class Options {
	private final Map<String, String> values;

	private Options(Map<String, String> values) {
		this.values = values;
	}

	/** @param known the names the program takes, without the dashes */
	static Options parse(List<String> args, Set<String> known) {
		Map<String, String> values = new HashMap<>();
		for (int i = 0; i < args.size(); i += 2) {
			String name = args.get(i).startsWith("--") ? args.get(i).substring(2) : null;
			if (name == null || !known.contains(name)) throw new IllegalArgumentException("Unknown option " + args.get(i) + "; known: " + known);
			if (i + 1 == args.size()) throw new IllegalArgumentException("Option " + args.get(i) + " needs a value");
			if (values.put(name, args.get(i + 1)) != null) throw new IllegalArgumentException("Option " + args.get(i) + " is given twice");
		}
		return new Options(values);
	}

	public Path path(String name) {
		String value = values.get(name);
		if (value == null) throw new IllegalArgumentException("Missing option --" + name);
		return Path.of(value);
	}

	/** A comma-separated list of files. */
	public List<Path> paths(String name) {
		List<Path> paths = new ArrayList<>();
		for (String part : Arrays.asList(path(name).toString().split(","))) paths.add(Path.of(part));
		return paths;
	}

	public boolean has(String name) {
		return values.containsKey(name);
	}
}
