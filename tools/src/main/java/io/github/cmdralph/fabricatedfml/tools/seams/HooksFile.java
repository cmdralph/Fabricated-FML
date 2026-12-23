package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.json.Json;

/**
 * {@code hooks.json}: the format of the launch's {@code seams.json}, with every trigger once and named by its place, and
 * the methods of each seam. The same seams give the same bytes.
 */
final class HooksFile {
	private HooksFile() {
	}

	static String write(List<HookSeams.Seam> seams) {
		Set<String> triggers = new TreeSet<>();
		seams.forEach(seam -> triggers.addAll(seam.triggers()));
		Map<String, Integer> places = new LinkedHashMap<>();
		triggers.forEach(trigger -> places.put(trigger, places.size()));
		List<Object> written = new ArrayList<>();
		for (HookSeams.Seam seam : seams) {
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("id", seam.id());
			one.put("triggers", seam.triggers().stream().map(places::get).sorted().toList());
			one.put("methods", seam.methods());
			written.add(one);
		}
		Map<String, Object> file = new LinkedHashMap<>();
		file.put("triggers", List.copyOf(triggers));
		file.put("seams", written);
		return Json.write(file, false) + "\n";
	}
}
