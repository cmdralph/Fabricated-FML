package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;

/**
 * Which copy of a mod is newer. By Maven's comparison some odd versions are newer than one another in a circle, so what is
 * better than what it replaces could be replaced by it again, for ever. Here the versions of each mod that are there stand in
 * one row, made once: Maven's order wherever its comparison is one. The odd ones come into it last, so that a jar with such a
 * version, which may never load, can't turn two others around.
 */
public final class Releases {
	/** Digits and dots, but for zeros only. */
	private static final String NUMBER = "(?=[0.]*+[1-9])\\d++(?:\\.\\d++)*+";
	/** Not one of the words that Maven takes for none at the end of a version. */
	private static final String WORD = "(?!(?:final|ga|release)(?![a-z]))[a-z]++";
	private static final String PART = WORD + "(?:\\.?+" + NUMBER + ")?+";
	/** Versions of numbers and words among which Maven's comparison has no circles. Reads each character a few times at most. */
	private static final Pattern ORDINARY = Pattern.compile("(?:" + NUMBER + "|" + PART + ")(?:[-+]?+" + PART + "|[-+]" + NUMBER + ")*+", Pattern.CASE_INSENSITIVE);

	private final Map<String, Map<String, Integer>> places = new HashMap<>();

	/** @param candidates all there are; one with a version too long to compare has no place, and is never used */
	public static Releases of(Collection<Candidate> candidates) {
		Map<String, Set<String>> versions = new HashMap<>();
		for (Candidate candidate : candidates) {
			if (Resolver.tooLong(candidate.file())) continue;
			for (Mod mod : candidate.file().mods()) versions.computeIfAbsent(mod.id(), id -> new TreeSet<>()).add(mod.version());
		}
		Releases releases = new Releases();
		versions.forEach((id, all) -> releases.places.put(id, places(all)));
		return releases;
	}

	/** @param versions in an order that doesn't depend on where they were found */
	private static Map<String, Integer> places(Set<String> versions) {
		List<List<String>> row = new ArrayList<>();
		List<String> odd = versions.stream().filter(version -> !isOrdinary(version)).toList();
		for (String version : Stream.concat(versions.stream().filter(Releases::isOrdinary), odd.stream()).toList()) {
			int low = 0;
			int high = row.size();
			List<String> same = null;
			while (low < high && same == null) {
				int middle = (low + high) / 2;
				int compared = Versions.compare(version, row.get(middle).get(0));
				if (compared == 0) same = row.get(middle);
				else if (compared < 0) high = middle;
				else low = middle + 1;
			}
			if (same != null) same.add(version);
			else row.add(low, new ArrayList<>(List.of(version)));
		}
		Map<String, Integer> places = new HashMap<>();
		for (int i = 0; i < row.size(); i++) {
			for (String version : row.get(i)) places.put(version, i);
		}
		return places;
	}

	static boolean isOrdinary(String version) {
		return ORDINARY.matcher(version).matches();
	}

	/** Compares two versions of the same mod, both among those this was made of. */
	int compare(String id, String version, String other) {
		Map<String, Integer> row = places.get(id);
		return Integer.compare(row.get(version), row.get(other));
	}

	/** Compares two jars by the version of their first mod, which is the same one. */
	int compare(Candidate candidate, Candidate other) {
		return compare(candidate.file().first().id(), candidate.file().first().version(), other.file().first().version());
	}

	/**
	 * Whether all mods of one are in the other too, in no older version, and something is gained: another mod, or a newer
	 * version of one.
	 */
	public boolean isBetter(List<Candidate> loaded, List<Candidate> than) {
		Map<String, String> versions = versions(loaded);
		Map<String, String> before = versions(than);
		boolean newer = false;
		for (Map.Entry<String, String> mod : before.entrySet()) {
			String version = versions.get(mod.getKey());
			int compared = version == null ? -1 : compare(mod.getKey(), version, mod.getValue());
			if (compared < 0) return false;
			if (compared > 0) newer = true;
		}
		return newer || versions.size() > before.size();
	}

	private static Map<String, String> versions(List<Candidate> loaded) {
		Map<String, String> versions = new HashMap<>();
		for (Candidate candidate : loaded) candidate.file().mods().forEach(mod -> versions.put(mod.id(), mod.version()));
		return versions;
	}
}
