package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** How much of the hooks each mod makes the launch load, as a page to read. */
final class HookReport {
	private final List<HookSeams.Seam> seams;
	private final Reach reach;
	private final int methods;

	HookReport(List<HookSeams.Seam> seams, Reach reach) {
		this.seams = seams;
		this.reach = reach;
		this.methods = (int) seams.stream().flatMap(seam -> names(seam).stream()).distinct().count();
	}

	/** What a set of mods makes the launch load. */
	record Load(int seams, int methods) {
	}

	/** The seams whose triggers the mods hit, those into whose classes they mix, and those always there. */
	Load load(List<ModFacts> mods) {
		Set<String> loaded = new TreeSet<>();
		int count = 0;
		for (HookSeams.Seam seam : seams) {
			if (!needed(seam, mods)) continue;
			count++;
			loaded.addAll(names(seam));
		}
		return new Load(count, loaded.size());
	}

	private boolean needed(HookSeams.Seam seam, List<ModFacts> mods) {
		if (seam.triggers().isEmpty()) return true;
		return mods.stream().anyMatch(mod -> mod.mixins().stream().anyMatch(seam.methods()::containsKey)
				|| seam.triggers().stream().anyMatch(trigger -> reach.hits(mod, trigger)));
	}

	private static List<String> names(HookSeams.Seam seam) {
		return seam.methods().entrySet().stream()
				.flatMap(entry -> entry.getValue().stream().map(method -> entry.getKey() + "#" + method)).toList();
	}

	/** A line a mod, the most loading first, and one for all of them together. */
	String page(List<ModFacts> mods) {
		StringBuilder page = new StringBuilder("seams\tmethods\tmod\n");
		record Line(String mod, Load load) {
		}
		mods.stream().map(mod -> new Line(mod.name(), load(List.of(mod))))
				.sorted(Comparator.comparingInt((Line line) -> line.load().methods()).reversed().thenComparing(Line::mod))
				.forEach(line -> page.append(line.load().seams()).append('\t').append(line.load().methods()).append('\t').append(line.mod())
						.append('\n'));
		Load all = load(mods);
		page.append(all.seams()).append('\t').append(all.methods()).append("\t(all ").append(mods.size()).append(" mods)\n");
		Load none = load(List.of());
		page.append(none.seams()).append('\t').append(none.methods()).append("\t(no mod)\n");
		page.append(seams.size()).append('\t').append(methods).append("\t(everything)\n");
		return page.toString();
	}
}
