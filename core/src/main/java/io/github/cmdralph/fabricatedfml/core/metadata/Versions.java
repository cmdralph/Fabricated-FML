package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.VersionRange;

/**
 * Maven's versions and ranges, with FML's reading of them.
 *
 * <p>A known limit: both platforms of NeoForge's dialect and Forge's are answered by this one version of maven-artifact,
 * 3.10.0. Forge 47 runs with 3.8.5, which orders some versions with letters in them differently: a version such as
 * {@code 1.20.1-0.5.1.hotfix}, or a bound such as {@code 1.20.1-0.5.1.f}, may be taken here and not by Forge, or by Forge
 * and not here, and 3.8.5 refuses a range such as {@code [1.0,1.0]}. {@code VersionsTest} has the cases.
 */
public final class Versions {
	/** Nothing is given back once matched: a range of mostly spaces took minutes to be found to be none. */
	private static final Pattern SIMPLE_RANGE = Pattern
			.compile("^\\s*+([\\[(])\\s*+([^,\\s\\])]*+)\\s*+(,?+)\\s*+([^,\\s\\])]*+)\\s*+([\\])])\\s*+$");

	private Versions() {
	}

	/** Whether a version is in a range; a blank range and a range naming only a recommended version hold everything. */
	public static boolean matches(String range, String version) throws MetadataException {
		if (range.isBlank()) return true;
		try {
			return VersionRange.createFromVersionSpec(range).containsVersion(new DefaultArtifactVersion(version));
		} catch (InvalidVersionSpecificationException e) {
			throw new MetadataException("'" + range + "' is no version range", e);
		}
	}

	/**
	 * Whether a range takes a version, or one that the platform counts it as, as Forge's {@code VersionSupportMatrix} does.
	 *
	 * @param countedAs the other versions it also counts as
	 */
	public static boolean matches(String range, String version, List<String> countedAs) throws MetadataException {
		if (matches(range, version)) return true;
		for (String other : countedAs) {
			if (matches(range, other)) return true;
		}
		return false;
	}

	public static int compare(String a, String b) {
		return new DefaultArtifactVersion(a).compareTo(new DefaultArtifactVersion(b));
	}

	/** A range in words, for the player. */
	public static String describe(String range) {
		if (range.isBlank()) return "any version";
		Matcher simple = SIMPLE_RANGE.matcher(range);
		if (!simple.matches()) return range;
		String low = simple.group(2);
		String high = simple.group(4);
		if (simple.group(3).isEmpty()) return low;
		String from = low.isEmpty() ? "" : (simple.group(1).equals("[") ? low + " or later" : "later than " + low);
		String to = high.isEmpty() ? "" : (simple.group(5).equals("]") ? "up to " + high : "before " + high);
		return from.isEmpty() && to.isEmpty() ? "any version" : from.isEmpty() ? to : to.isEmpty() ? from : from + ", " + to;
	}
}
