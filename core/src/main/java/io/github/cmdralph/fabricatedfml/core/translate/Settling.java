package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Environment;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolution;
import io.github.cmdralph.fabricatedfml.core.resolve.Resolver;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;
import io.github.cmdralph.fabricatedfml.core.translate.Translator.Translated;

/** Drops what can't work, and what needs it, until all that is left can. */
public final class Settling {
	/**
	 * In how many rounds mods of one jar may turn out broken; after that the next takes the whole jar with it. A jar may
	 * bundle a thousand mods of which each breaks the next, and each round looks at all mods again.
	 */
	static final int PATIENCE = 3;

	private final Discovery discovery;
	private final Platform platform;
	private final Environment environment;
	private final Map<String, String> taken;
	private final Collection<String> ours;

	/** @param ids of all mods that will be there */
	public record Outcome(Resolution resolution, List<Translated> mods, List<Library> libraries, Set<String> ids) {
	}

	/** Translates and checks the mods together. */
	public interface Translation {
		List<Translated> translate(List<ModJar> mods, List<Library> libraries, Set<String> ids)
				throws IOException, JsonException, ReflectiveOperationException;
	}

	/**
	 * @param taken the names of mixin configs that are used already, with whose they are
	 * @param ours  those of the platform's runtime and seams
	 */
	public Settling(Discovery discovery, Platform platform, Environment environment, Map<String, String> taken, Collection<String> ours) {
		this.discovery = discovery;
		this.platform = platform;
		this.environment = environment;
		this.taken = taken;
		this.ours = ours;
	}

	/** @param off the ids of mods the player turned off */
	public Outcome settle(Collection<String> off, Translation translation) throws IOException, JsonException, ReflectiveOperationException {
		Map<Candidate, String> unusable = new LinkedHashMap<>(discovery.unsupported());
		Map<Candidate, ModJar> usable = new LinkedHashMap<>();
		for (ModJar mod : discovery.mods()) {
			if (mod.file().mods().stream().noneMatch(one -> off.contains(one.id()))) usable.put(mod.candidate(), mod);
			else unusable.put(mod.candidate(), "turned off in config/" + Config.FILE_NAME);
		}
		Resolution resolution = Resolver.resolve(List.copyOf(usable.keySet()), unusable, environment);
		Map<Candidate, Integer> brokenRounds = new HashMap<>();
		while (true) {
			Map<Candidate, String> broken = new LinkedHashMap<>();
			Set<String> ids = ids(resolution);
			List<ModJar> loading = resolution.loaded().stream().map(usable::get).toList();
			List<Library> libraries = discovery.libraries(resolution.loaded(), broken);
			MixinConfigs.unfit(loading, platform, ids, taken, ours).forEach(broken::putIfAbsent);
			List<Translated> result = List.of();
			if (broken.isEmpty()) {
				result = translation.translate(loading, libraries, ids);
				for (Translated one : result) {
					if (!one.verdict().broken().isEmpty()) broken.put(one.mod().candidate(), Verdict.shorten(one.verdict().broken()));
				}
			}
			if (broken.isEmpty()) broken.putAll(MixinConfigs.clashes(loading, ids));
			if (broken.isEmpty()) return new Outcome(resolution, result, libraries, ids);
			addTheirJars(broken, loading, brokenRounds);
			resolution = Resolver.without(resolution, broken, environment);
		}
	}

	private static void addTheirJars(Map<Candidate, String> broken, List<ModJar> loading, Map<Candidate, Integer> brokenRounds) {
		Map<Candidate, String> jars = new LinkedHashMap<>();
		for (ModJar mod : loading) {
			String reason = broken.get(mod.candidate());
			if (reason != null) jars.putIfAbsent(mod.outermost(), "its jar also holds " + mod.file().first().id() + ", which can't be loaded: " + reason);
		}
		jars.keySet().removeIf(jar -> brokenRounds.merge(jar, 1, Integer::sum) <= PATIENCE);
		for (ModJar mod : loading) {
			String reason = jars.get(mod.outermost());
			if (reason != null) broken.putIfAbsent(mod.candidate(), reason);
		}
	}

	private Set<String> ids(Resolution resolution) {
		Set<String> ids = new HashSet<>(environment.fabric().keySet());
		ids.addAll(environment.provided().keySet());
		for (Candidate candidate : resolution.loaded()) candidate.file().mods().forEach(mod -> ids.add(mod.id()));
		return ids;
	}
}
