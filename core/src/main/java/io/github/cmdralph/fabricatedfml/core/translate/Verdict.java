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
	public Verdict {
		broken = List.copyOf(broken);
		unproven = List.copyOf(unproven);
		triggers = Set.copyOf(triggers);
	}
}
