package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The ranked seams, as data and as a page to read. */
final class SeamsReport {
	private static final String COMMAND = "`scripts/seams.sh`";

	/** A mod and the names of the triggers it hits. */
	record Reached(String mod, List<String> via) {
	}

	/** A seam with what is known of it. */
	record Entry(String id, List<Trigger> triggers, List<HookPoint> points, List<OurMixins.Status> statuses, List<Reached> mods,
			boolean clientOnly) {
		String status() {
			long open = statuses.stream().filter(status -> status == OurMixins.Status.OPEN).count();
			// Without a hook point nothing of it has been written.
			if (statuses.isEmpty()) return "open";
			return open == 0 ? "done" : open == statuses.size() ? "open" : "part";
		}

		String side() {
			return clientOnly ? "client" : "both";
		}
	}

	private static final Comparator<Entry> RANK = Comparator.comparingInt((Entry entry) -> entry.mods().size()).reversed()
			.thenComparing(Comparator.comparingInt((Entry entry) -> entry.points().size()).reversed()).thenComparing(Entry::id);

	private final List<Entry> entries;
	private final int methods;
	private final List<ModFacts> mods;
	private final ModScan scan;

	private final String product;

	/** @param product what the platform is called */
	SeamsReport(String product, List<Entry> entries, int methods, List<ModFacts> mods, ModScan scan) {
		this.product = product;
		this.entries = entries.stream().sorted(RANK).toList();
		this.methods = methods;
		this.mods = mods.stream().sorted(Comparator.comparing(ModFacts::name)).toList();
		this.scan = scan;
	}

	private Map<String, Integer> totals() {
		Map<String, Integer> totals = new LinkedHashMap<>();
		totals.put("seams", entries.size());
		totals.put("seamsReached", (int) entries.stream().filter(entry -> !entry.mods().isEmpty()).count());
		for (String status : List.of("done", "part", "open")) {
			totals.put("seams-" + status, (int) entries.stream().filter(entry -> entry.status().equals(status)).count());
		}
		// A point that two seams share counts once.
		Map<HookPoint, OurMixins.Status> points = new LinkedHashMap<>();
		for (Entry entry : entries) {
			for (int i = 0; i < entry.points().size(); i++) points.put(entry.points().get(i), entry.statuses().get(i));
		}
		totals.put("hookPoints", points.size());
		for (OurMixins.Status status : OurMixins.Status.values()) {
			totals.put("hookPoints-" + status.label(), (int) points.values().stream().filter(status::equals).count());
		}
		totals.put("methodsWithHooks", methods);
		totals.put("mods", mods.size());
		totals.put("modsUnsupported", (int) mods.stream().filter(mod -> !mod.unsupported().isEmpty()).count());
		totals.put("skippedJars", scan.skippedJars.size());
		totals.put("skippedClasses", scan.skippedClasses.size());
		totals.put("skippedFiles", scan.skippedFiles.size());
		return totals;
	}

	private List<ModScan.Skipped> skippedJars() {
		return scan.skippedJars.stream().sorted(Comparator.comparing(ModScan.Skipped::jar).thenComparing(ModScan.Skipped::reason)).toList();
	}

	Map<String, Object> json() {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("totals", totals());
		json.put("seams", entries.stream().map(SeamsReport::json).toList());
		List<Object> unsupported = new ArrayList<>();
		for (ModFacts mod : mods) {
			if (!mod.unsupported().isEmpty()) unsupported.add(Map.of("mod", mod.name(), "reasons", List.copyOf(mod.unsupported())));
		}
		// In one order, whatever a map of two would do.
		json.put("unsupported", unsupported.stream().map(one -> ordered((Map<?, ?>) one, "mod", "reasons")).toList());
		Map<String, Object> skipped = new LinkedHashMap<>();
		skipped.put("jars", skippedJars().stream().map(one -> ordered(Map.of("jar", one.jar(), "reason", one.reason()), "jar", "reason")).toList());
		skipped.put("classes", scan.skippedClasses.stream().sorted().toList());
		skipped.put("files", scan.skippedFiles.stream().sorted().toList());
		json.put("skipped", skipped);
		return json;
	}

	private static Map<String, Object> ordered(Map<?, ?> map, String... keys) {
		Map<String, Object> ordered = new LinkedHashMap<>();
		for (String key : keys) ordered.put(key, map.get(key));
		return ordered;
	}

	private static Map<String, Object> json(Entry entry) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("id", entry.id());
		json.put("status", entry.status());
		json.put("side", entry.side());
		json.put("mods", entry.mods().size());
		List<Object> reached = new ArrayList<>();
		for (Reached one : entry.mods()) {
			Map<String, Object> mod = new LinkedHashMap<>();
			mod.put("mod", one.mod());
			mod.put("via", one.via());
			reached.add(mod);
		}
		json.put("reachedBy", reached);
		json.put("triggers", entry.triggers().stream().map(SeamsReport::json).toList());
		List<Object> points = new ArrayList<>();
		for (int i = 0; i < entry.points().size(); i++) {
			HookPoint point = entry.points().get(i);
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("at", point.at());
			one.put("hook", point.hook().toString());
			one.put("status", entry.statuses().get(i).label());
			points.add(one);
		}
		json.put("points", points);
		return json;
	}

	private static Map<String, Object> json(Trigger trigger) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("type", trigger.type().label());
		json.put("name", trigger.name());
		if (!trigger.on().isEmpty()) json.put("on", trigger.on());
		return json;
	}

	String markdown() {
		Map<String, Integer> totals = totals();
		StringBuilder out = new StringBuilder("# Seams\n\n");
		out.append("Generated by ").append(COMMAND).append("; don't edit. Each seam is a family of places where ").append(product)
				.append("'s patched Minecraft calls into ").append(product).append(", ranked by how many corpus mods reach it.\n\n");
		out.append("| Total | Count |\n|---|--:|\n");
		totals.forEach((name, count) -> out.append("| ").append(name).append(" | ").append(count).append(" |\n"));
		out.append("\n| Rank | Seam | Mods | Hook points | Side | Status |\n|--:|---|--:|--:|---|---|\n");
		int rank = 0;
		for (Entry entry : entries) {
			if (entry.mods().isEmpty()) continue;
			out.append("| ").append(++rank).append(" | `").append(entry.id()).append("` | ").append(entry.mods().size()).append(" | ")
					.append(entry.points().size()).append(" | ").append(entry.side()).append(" | ").append(entry.status()).append(" |\n");
		}
		out.append("\n## Mods this build can't translate\n\n").append(totals.get("modsUnsupported")).append(" of ").append(mods.size()).append(".\n");
		for (ModFacts mod : mods) {
			if (!mod.unsupported().isEmpty()) out.append("\n- ").append(mod.name()).append(": ").append(String.join("; ", mod.unsupported()));
		}
		if (totals.get("modsUnsupported") > 0) out.append('\n');
		if (!scan.skippedJars.isEmpty()) {
			out.append("\n## Jars that could not be read\n\n").append(scan.skippedJars.size()).append(".\n\n");
			skippedJars().forEach(one -> out.append("- ").append(one.jar()).append(": ").append(one.reason()).append('\n'));
		}
		List<String> unreached = entries.stream().filter(entry -> entry.mods().isEmpty()).map(entry -> "`" + entry.id() + "`").sorted().toList();
		out.append("\n## Seams no mod reaches\n\n").append(unreached.size()).append(" seams.\n\n")
				.append(unreached.stream().collect(Collectors.joining(", "))).append('\n');
		return out.toString();
	}
}
