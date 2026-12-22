package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.List;
import java.util.Set;

/**
 * What checking a mod found.
 *
 * @param broken   what will certainly stop the mod from loading
 * @param unproven what may go wrong while it runs
 * @param triggers the seam triggers its code hits
 */
public record Verdict(List<String> broken, List<String> unproven, Set<String> triggers) {
	/** Among the problems where more were found than are kept. */
	static final String MORE = "and more, which are not listed";
	private static final int SHOWN = 10;

	public Verdict {
		broken = List.copyOf(broken);
		unproven = List.copyOf(unproven);
		triggers = Set.copyOf(triggers);
	}

	/** The first few problems, after their number where there are more: the report may cut the end off. */
	public static String shorten(List<String> problems) {
		List<String> kept = problems.stream().filter(problem -> !problem.equals(MORE)).toList();
		String shown = String.join("; ", kept.subList(0, Math.min(SHOWN, kept.size())));
		if (kept.size() <= SHOWN) return shown;
		return (kept.size() == problems.size() ? "" : "more than ") + kept.size() + " problems, among them: " + shown;
	}
}
