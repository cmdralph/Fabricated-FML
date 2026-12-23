package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * Has the resources of each mod come after those of the mods that load before it, so that they replace those, as on the
 * platform. Fabric API goes by the mods' ids, but for what a mod's metadata says.
 */
public final class ResourceOrder {
	private static final String KEY = "fabric:resource_load_order";
	private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");

	/**
	 * By folder, the id of the last mod that has something in it. Fabric API sorts each folder's by itself, and passes over
	 * what the metadata of a mod without any says.
	 */
	private final Map<String, String> last = new TreeMap<>();

	/** @param platform the id of the mod with the platform's own resources, which come first */
	public ResourceOrder(String platform) {
		last.put("assets/", platform);
		last.put("data/", platform);
	}

	/**
	 * To be asked in the order the mods load in.
	 *
	 * @param metadata a mod's {@code fabric.mod.json}
	 * @param jar      where its resources are
	 * @return the metadata with what its resources come after
	 */
	public String add(String metadata, SafeArchive jar) throws JsonException {
		Map<String, Object> json = new LinkedHashMap<>(Json.parseObject(metadata));
		Set<String> after = new TreeSet<>();
		for (Map.Entry<String, String> one : last.entrySet()) {
			if (hasAny(jar, one.getKey())) after.add(one.setValue((String) json.get("id")));
		}
		if (after.isEmpty()) return metadata;
		json.put("custom", Map.of(KEY, Map.of("after", after.stream().toList())));
		return Json.write(json, true);
	}

	private static boolean hasAny(SafeArchive jar, String folder) {
		for (String name : jar.entryNames()) {
			if (!name.startsWith(folder)) continue;
			int end = name.indexOf('/', folder.length());
			if (end > 0 && NAMESPACE.matcher(name.substring(folder.length(), end)).matches()) return true;
		}
		return false;
	}
}
