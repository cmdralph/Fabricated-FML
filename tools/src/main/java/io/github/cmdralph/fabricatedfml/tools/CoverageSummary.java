package io.github.cmdralph.fabricatedfml.tools;

import java.util.Map;
import java.util.TreeMap;

/** The coverage as a page to read: how many differences of each kind, and in which packages. */
final class CoverageSummary {
	private static final int PACKAGE_DEPTH = 3;

	private CoverageSummary() {
	}

	static String toMarkdown(Coverage.Result result) {
		StringBuilder out = new StringBuilder("# Coverage\n\n| Difference | Count |\n|---|--:|\n");
		Coverage.totals(result).forEach((kind, count) -> out.append("| ").append(kind).append(" | ").append(count).append(" |\n"));
		Map<String, Map<Change.Kind, Integer>> packages = new TreeMap<>();
		for (Change change : result.changes()) {
			packages.computeIfAbsent(topPackage(change.owner()), key -> new TreeMap<>()).merge(change.kind(), 1, Integer::sum);
		}
		out.append("\n| Package | Changed methods | Added methods | Added fields | All differences |\n|---|--:|--:|--:|--:|\n");
		packages.forEach((name, counts) -> out.append("| ").append(name)
				.append(" | ").append(counts.getOrDefault(Change.Kind.METHOD_CODE, 0))
				.append(" | ").append(counts.getOrDefault(Change.Kind.METHOD_ADDED, 0))
				.append(" | ").append(counts.getOrDefault(Change.Kind.FIELD_ADDED, 0))
				.append(" | ").append(counts.entrySet().stream().filter(entry -> entry.getKey() != Change.Kind.METHOD_RECOMPILED)
						.mapToInt(Map.Entry::getValue).sum())
				.append(" |\n"));
		return out.toString();
	}

	/** The first packages of a class's name, e.g. {@code net/minecraft/world}. */
	static String topPackage(String name) {
		String[] parts = name.split("/");
		return String.join("/", java.util.Arrays.copyOf(parts, Math.min(PACKAGE_DEPTH, parts.length - 1)));
	}
}
