package io.github.cmdralph.fabricatedfml.bridge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.Rejection;
import io.github.cmdralph.fabricatedfml.core.world.InstalledNow;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord.Missing;

/**
 * Compares a world with the mods of this launch, for the mixins that open worlds. They are there whether or not a mod of
 * the platform is: the world that lost its last one needs it most.
 */
public final class WorldGuard {
	private static volatile WorldGuard current;

	private final InstalledNow mods;
	private final Callable<Set<String>> fabric;
	private final Path config;

	/** @param damaged what is wrong with the world's record, or null */
	public record Findings(List<Missing> missing, String damaged) {
		public Findings {
			missing = List.copyOf(missing);
		}

		public boolean fine() {
			return missing.isEmpty() && damaged == null;
		}
	}

	/** @param fabric the ids of the Fabric mods, looked for only when a world needs them */
	WorldGuard(List<Candidate> loaded, List<Rejection> disabled, Callable<Set<String>> fabric, Path config) {
		this.mods = InstalledNow.of(loaded, disabled, Set.of());
		this.fabric = fabric;
		this.config = config;
	}

	static void set(WorldGuard guard) {
		current = guard;
	}

	public static WorldGuard get() {
		return current;
	}

	/** What the world at this folder would lose now, without what the settings confirm as gone on purpose. */
	public Findings check(Path world) {
		WorldRecord record;
		try {
			record = WorldRecord.read(world);
		} catch (JsonException | IOException e) {
			return new Findings(List.of(), String.valueOf(e.getMessage()));
		}
		List<Missing> missing = record.missing(mods);
		if (missing.isEmpty()) return new Findings(missing, null);
		try {
			missing = record.missing(new InstalledNow(mods.mods(), mods.disabled(), fabric.call()));
		} catch (Exception e) {
			throw new IllegalStateException("Could not look at the installed Fabric mods", e);
		}
		if (missing.isEmpty()) return new Findings(missing, null);
		List<String> confirmed = Config.load(config).config().confirmedMissingMods();
		return new Findings(missing.stream().filter(one -> !confirmed.contains(one.id())).toList(), null);
	}

	/** Notes this launch's mods in a world that is about to load. */
	public void record(Path world) throws IOException {
		new WorldRecord(mods.mods()).write(world);
	}
}
