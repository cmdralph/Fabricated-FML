package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.tools.VersionRange;

/**
 * The cases that {@link HookSoundness} finds and that are right as they are, each with its reason, in the form of
 * {@code lost.txt}: {@code #} starts a comment and a line is one of
 *
 * <pre>
 * [&lt;first&gt;-&lt;last&gt;] &lt;package&gt;/         whatever is found in the classes under it
 * [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name&gt;    whatever is found in its methods of that name
 * [&lt;first&gt;-&lt;last&gt;] &lt;owner&gt;.&lt;name&gt;    this field, whoever reads it
 * [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;           this missing class, whoever uses it
 * </pre>
 *
 * The range is optional, and a line that nothing is found for fails the build too.
 */
final class UnsoundList {
	private final Set<String> lines = new LinkedHashSet<>();
	private final Set<String> unused = new LinkedHashSet<>();

	UnsoundList(List<String> reasons, String minecraft) {
		for (String raw : reasons) {
			String line = raw.replaceAll("(^|\\s)#.*", "").strip();
			if (line.isEmpty()) continue;
			String[] words = line.split("\\s+");
			boolean isRanged = VersionRange.is(words[0]);
			if (words.length != (isRanged ? 2 : 1)) throw new IllegalArgumentException("Not a reason: " + raw);
			if (!isRanged || VersionRange.covers(words[0], minecraft)) lines.add(words[words.length - 1]);
		}
		unused.addAll(lines);
	}

	/**
	 * @param place   where it was found, as {@code class#name(args)ret}
	 * @param subject the missing class, or the field as {@code class.name}
	 */
	boolean allows(String place, String subject) {
		String method = place.substring(0, place.indexOf('('));
		List<String> found = lines.stream().filter(line -> line.endsWith("/") ? place.startsWith(line) : line.equals(method) || line.equals(subject))
				.toList();
		found.forEach(unused::remove);
		return !found.isEmpty();
	}

	/** The lines that nothing asked for, each as a fault. */
	List<String> unused() {
		return unused.stream().map(line -> "nothing is found for " + line + ": take its line out").toList();
	}
}
