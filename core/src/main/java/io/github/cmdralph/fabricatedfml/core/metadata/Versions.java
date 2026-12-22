package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.VersionRange;

/** Maven's versions and ranges, with FML's reading of them. */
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
