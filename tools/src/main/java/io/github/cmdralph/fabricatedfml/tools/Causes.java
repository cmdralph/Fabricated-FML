package io.github.cmdralph.fabricatedfml.tools;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * Says for what is left out for needing something else what comes first: the thing needed may be left out for needing
 * something too, and only the one at the end of that line says what there is to do.
 */
public final class Causes {
	/**
	 * Why a listing leaves something out.
	 *
	 * @param needs what it lacks, as {@code class}, {@code class.name(args)ret} or {@code class.name:desc}; null where it
	 *              is left out for itself
	 */
	public record Cause(String detail, String needs) {
		static Cause of(Map<String, Object> entry) {
			return new Cause((String) entry.get("detail"), (String) entry.get("needs"));
		}
	}

	private Causes() {
	}

	/**
	 * Adds to the details of the entries what their lack goes back to.
	 *
	 * @param entries the left-out entries of a listing, each with {@code key}, {@code detail} and, for a lack, {@code needs}
	 * @param over    what says why something is left out before what the listing itself says
	 * @param under   what else is left out
	 * @param classes the patched game, to find the class that declares what is lacked
	 */
	public static void explain(List<Map<String, Object>> entries, Map<String, Cause> over, Map<String, Cause> under, ClassIndex classes) {
		Map<String, Cause> all = new TreeMap<>(under);
		entries.forEach(entry -> all.put((String) entry.get("key"), Cause.of(entry)));
		all.putAll(over);
		for (Map<String, Object> entry : entries) {
			if (entry.get("needs") == null) continue;
			Set<String> seen = new HashSet<>(Set.of((String) entry.get("key")));
			String root = null;
			for (String needs = (String) entry.get("needs"); needs != null;) {
				String key = key(needs, classes);
				Cause cause = all.get(key);
				if (cause == null || !seen.add(key)) break;
				root = key;
				needs = cause.needs();
			}
			if (root != null) entry.put("detail", entry.get("detail") + "; first, " + root + " is left out: " + all.get(root).detail());
		}
	}

	/** The key a listing has for something that is lacked: under the class that declares it. */
	private static String key(String needs, ClassIndex classes) {
		int dot = needs.indexOf('.');
		if (dot < 0) return needs;
		String owner = needs.substring(0, dot);
		String member = needs.substring(dot + 1);
		String declarer = Links.declarer(classes, owner, member);
		return (declarer == null ? owner : declarer) + "#" + member;
	}
}
