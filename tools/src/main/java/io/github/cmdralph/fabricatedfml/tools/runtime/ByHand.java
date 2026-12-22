package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The members that the listing of generated ones leaves to our own code, by class. */
final class ByHand {
	private ByHand() {
	}

	static Map<String, List<String>> of(Map<String, Object> listing) {
		Map<String, List<String>> members = new TreeMap<>();
		for (Object one : (List<?>) listing.get("left-out")) {
			Map<?, ?> left = (Map<?, ?>) one;
			if (!"by-hand".equals(left.get("reason"))) continue;
			String[] key = String.valueOf(left.get("key")).split("#", 2);
			members.computeIfAbsent(key[0], name -> new ArrayList<>()).add(key[1]);
		}
		return members;
	}
}
