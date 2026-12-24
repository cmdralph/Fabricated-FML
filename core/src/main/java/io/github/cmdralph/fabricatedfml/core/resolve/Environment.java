package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
 * @param missing  why a language loader that a jar brings isn't there, by its name
 * @param files    what the platform's lists of files hold that is no candidate, which the load order depends on: libraries
 *                 in the mods folder, and what Fabric Loader loads
 * @param platform the platform's own jar with what it bundles, or null where that isn't known
 * @param rules    how the platform's loader checks and orders mods
 */
public record Environment(boolean client, Map<String, String> provided, Map<String, String> fabric, Map<String, String> loaders,
		Map<String, String> missing, List<JarTree> files, JarTree platform, PlatformRules rules) {
	/** The version of a jar that names none; FML takes it to be in every range. */
	static final String NO_VERSION = "0.0NONE";

	public Environment {
		provided = Map.copyOf(provided);
		// The platform allows no dash in an id, so my-lib of Fabric is my_lib there.
		Map<String, String> both = new HashMap<>(fabric);
		new TreeMap<>(fabric).forEach((id, version) -> both.putIfAbsent(id.replace('-', '_'), version));
		fabric = Map.copyOf(both);
		loaders = Map.copyOf(loaders);
		missing = Map.copyOf(missing);
		files = List.copyOf(files);
	}

	/** With NeoForge's rules, and nothing but the mods in the platform's lists. */
	public Environment(boolean client, Map<String, String> provided, Map<String, String> fabric, Map<String, String> loaders) {
		this(client, provided, fabric, loaders, Map.of(), List.of(), null, PlatformRules.PLAIN);
	}

	/** The same beside these files. */
	public Environment withFiles(List<JarTree> files, JarTree platform) {
		return new Environment(client, provided, fabric, loaders, missing, files, platform, rules);
	}

	/** The same as this platform's loader checks and orders it. */
	public Environment under(PlatformRules rules) {
		return new Environment(client, provided, fabric, loaders, missing, files, platform, rules);
	}

	/** The same with these language loaders, which depend on the mods that are there. */
	public Environment withLoaders(Map<String, String> loaders, Map<String, String> missing) {
		return new Environment(client, provided, fabric, loaders, missing, files, platform, rules);
	}

	/**
	 * The same as these mods see it. An id with a dot is another spelling of Fabric's with a dash, and is there only where
	 * a mod asks for it.
	 */
	public Environment askedBy(Collection<ModFile> files) {
		Map<String, String> spelled = new HashMap<>(fabric);
		for (ModFile file : files) {
			for (ModFile.Mod mod : file.mods()) {
				for (ModFile.Dependency dependency : mod.dependencies()) {
					String version = fabricVersion(dependency.id());
					if (version != null) spelled.put(dependency.id(), version);
				}
			}
		}
		return new Environment(client, provided, spelled, loaders, missing, this.files, platform, rules);
	}

	/** The version of the Fabric mod that stands for a mod of the platform, as Fabric writes it, or null. */
	String fabricVersion(String id) {
		String version = fabric.get(id);
		return version == null ? fabric.get(FabricMetadata.fabricId(id)) : version;
	}

	/** The mod with this id among these, or null; its version is the one to compare with {@code range}. */
	Survivors.Present find(String id, String range) {
		String version = provided.get(id);
		if (version != null) return new Survivors.Present(version, version);
		version = fabric.get(id);
		return version == null ? null : new Survivors.Present(compared(version, range), version);
	}

	/** The Fabric mods as the platform lists mods: under ids it accepts, with versions it can compare. */
	public Map<String, String> fabricMods() {
		Map<String, String> mods = new TreeMap<>();
		fabric.forEach((id, version) -> {
			if (ModsTomlParser.isModId(id) && !provided.containsKey(id)) mods.put(id, compared(version, ""));
		});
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
	 * count, but for a range that names a build itself ({@code 1.2+mc26.3}). One that starts with no digit can't be
	 * compared, so it is in every range.
	 */
	static String compared(String version, String range) {
		int build = version.indexOf('+');
		if (build >= 0 && range.indexOf('+') < 0) version = version.substring(0, build);
		return version.isEmpty() || version.charAt(0) < '0' || version.charAt(0) > '9' ? NO_VERSION : version;
	}
}
