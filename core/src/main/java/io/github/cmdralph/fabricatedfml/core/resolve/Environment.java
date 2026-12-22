package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.translate.FabricMetadata;

/**
 * What is there besides the candidates.
 *
 * @param provided id to version of the game, the platform and its language loader
 * @param fabric   id to version, as Fabric writes it, of the installed Fabric mods; an id with a dash is there with an
 *                 underscore too
 * @param loaders  language loader name to version
 * @param builds   the ids in {@code fabric} whose versions are compared with the build they name
 */
public record Environment(boolean client, Map<String, String> provided, Map<String, String> fabric, Map<String, String> loaders, Set<String> builds) {
	/** The version of a jar that names none; FML takes it to be in every range. */
	static final String NO_VERSION = "0.0NONE";

	public Environment {
		provided = Map.copyOf(provided);
		// The platform allows no dash in an id, so my-lib of Fabric is my_lib there.
		Map<String, String> both = new HashMap<>(fabric);
		new TreeMap<>(fabric).forEach((id, version) -> both.putIfAbsent(id.replace('-', '_'), version));
		fabric = Map.copyOf(both);
		loaders = Map.copyOf(loaders);
		builds = Set.copyOf(builds);
	}

	public Environment(boolean client, Map<String, String> provided, Map<String, String> fabric, Map<String, String> loaders) {
		this(client, provided, fabric, loaders, Set.of());
	}

	/**
	 * The same as these mods see it. An id with a dot is another spelling of Fabric's with a dash, and is there only where
	 * a mod asks for it. A range that names a build ({@code 1.2+mc26.3}) is meant for whole versions.
	 */
	public Environment askedBy(Collection<ModFile> files) {
		Map<String, String> spelled = new HashMap<>(fabric);
		Set<String> named = new HashSet<>(builds);
		for (ModFile file : files) {
			for (ModFile.Mod mod : file.mods()) {
				for (ModFile.Dependency dependency : mod.dependencies()) {
					String version = fabricVersion(dependency.id());
					if (version == null) continue;
					spelled.put(dependency.id(), version);
					if (dependency.range().indexOf('+') >= 0) named.add(dependency.id());
				}
			}
		}
		return new Environment(client, provided, spelled, loaders, named);
	}

	/** The version of the Fabric mod that stands for a mod of the platform, as Fabric writes it, or null. */
	String fabricVersion(String id) {
		String version = fabric.get(id);
		return version == null ? fabric.get(FabricMetadata.fabricId(id)) : version;
	}

	/** The Fabric mods as the platform lists mods: under ids it accepts, with versions it can compare. */
	public Map<String, String> fabricMods() {
		Map<String, String> mods = new TreeMap<>();
		for (String id : fabric.keySet()) {
			if (ModsTomlParser.isModId(id) && !provided.containsKey(id)) mods.put(id, compared(id));
		}
		return mods;
	}

	/** The ids the platform lists besides the candidates'. */
	Set<String> listed() {
		Set<String> ids = new HashSet<>(fabricMods().keySet());
		ids.addAll(provided.keySet());
		return ids;
	}

	/**
	 * A Fabric mod's version for the platform to compare: Fabric's are semantic ones, where what follows a plus doesn't
	 * count, and one that starts with no digit can't be compared, so it is in every range.
	 */
	String compared(String id) {
		String version = fabric.get(id);
		int build = version.indexOf('+');
		if (build >= 0 && !builds.contains(id)) version = version.substring(0, build);
		return version.isEmpty() || version.charAt(0) < '0' || version.charAt(0) > '9' ? NO_VERSION : version;
	}
}
