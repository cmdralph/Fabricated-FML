package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.Collection;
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
	 * From this round on a mod that can't work takes its whole jar with it. One jar may bundle a thousand mods of which each
	 * breaks the next; with this there are at most as many rounds more as there are jars in the mods folder.
	 */
	static final int PATIENCE = 10;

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
		for (int round = 0;; round++) {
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
			if (broken.isEmpty()) broken.putAll(MixinConfigs.clashes(loading));
			if (broken.isEmpty()) return new Outcome(resolution, result, libraries, ids);
			if (round >= PATIENCE) addTheirJars(broken, resolution.loaded());
			resolution = Resolver.without(resolution, broken, environment);
		}
	}

	private void addTheirJars(Map<Candidate, String> broken, List<Candidate> loaded) {
		Map<Candidate, String> jars = new LinkedHashMap<>();
		broken.forEach((one, reason) -> jars.putIfAbsent(discovery.outermost(one), "its jar also holds " + one.file().first().id() + ", which can't be loaded: " + reason));
		for (Candidate candidate : loaded) {
			String reason = jars.get(discovery.outermost(candidate));
			if (reason != null) broken.putIfAbsent(candidate, reason);
		}
	}

	private Set<String> ids(Resolution resolution) {
		Set<String> ids = new HashSet<>(environment.fabric().keySet());
		ids.addAll(environment.provided().keySet());
		for (Candidate candidate : resolution.loaded()) candidate.file().mods().forEach(mod -> ids.add(mod.id()));
		return ids;
	}
}
