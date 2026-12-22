package io.github.cmdralph.fabricatedfml.tools;

import java.util.List;
import java.util.Map;

/** What a run of the generator lists as taken and as left out. */
record Listing(AddedMembers.Result result) {
	/** Why a member or class was left out, or null when it wasn't. */
	String reason(String key) {
		return ((List<?>) result.listing().get("left-out")).stream().map(entry -> (Map<?, ?>) entry)
				.filter(entry -> entry.get("key").equals(key)).map(entry -> (String) entry.get("reason")).findFirst().orElse(null);
	}

	List<String> methods() {
		return classes("methods");
	}

	private List<String> classes(String kind) {
		return ((List<?>) result.listing().get("classes")).stream()
				.flatMap(entry -> ((List<?>) ((Map<?, ?>) entry).get(kind)).stream()).map(String::valueOf).sorted().toList();
	}
}
