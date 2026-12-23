package io.github.cmdralph.fabricatedfml.bridge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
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

	/**
	 * @param missing   the mods the world would lose
	 * @param damaged   what is wrong with the world's record, or null
	 * @param confirmed those the settings say are gone on purpose
	 * @param spent     ids the settings list as gone although the world doesn't miss them
	 * @param settings  what is wrong with the settings file
	 * @param unread    installed jars that can't be read, which may hold what is missing without a reason
	 */
	public record Findings(List<Missing> missing, String damaged, List<Missing> confirmed, List<String> spent, List<String> settings,
			List<String> unread) {
		public Findings {
			missing = List.copyOf(missing);
			confirmed = List.copyOf(confirmed);
			spent = List.copyOf(spent);
			settings = List.copyOf(settings);
			unread = List.copyOf(unread);
		}

		private Findings(List<Missing> missing, String damaged, List<String> unread) {
			this(missing, damaged, List.of(), List.of(), List.of(), unread);
		}

		public boolean fine() {
			return missing.isEmpty() && damaged == null;
		}
	}

	/** @param fabric the ids of the Fabric mods, looked for only when a world needs them */
	WorldGuard(InstalledNow mods, Callable<Set<String>> fabric, Path config) {
		this.mods = mods;
		this.fabric = fabric;
		this.config = config;
	}

	static void set(WorldGuard guard) {
		current = guard;
	}

	/**
	 * A mod that was to load turned out unable to, as the game started: a world it was in would lose what is its own.
	 */
	public static synchronized void failed(String id, String reason) {
		WorldGuard guard = current;
		if (guard != null) current = new WorldGuard(guard.mods.without(id, reason), guard.fabric, guard.config);
	}

	public static WorldGuard get() {
		return current;
	}

	/** What the world at this folder would lose now. */
	public Findings check(Path world) {
		WorldRecord record;
		try {
			record = WorldRecord.read(world);
		} catch (JsonException | IOException e) {
			return new Findings(List.of(), String.valueOf(e.getMessage()), List.of());
		}
		List<Missing> missing = record.missing(mods);
		if (missing.isEmpty()) return new Findings(missing, null, List.of());
		try {
			missing = record.missing(mods.with(fabric.call()));
		} catch (Exception e) {
			throw new IllegalStateException("Could not look at the installed Fabric mods", e);
		}
		boolean unexplained = missing.stream().anyMatch(one -> one.reason().isEmpty());
		return new Findings(missing, null, unexplained ? mods.unread() : List.of());
	}

	/** The same for a dedicated server, where nobody can be asked: its settings say what is gone on purpose. */
	public Findings checkForServer(Path world) {
		Findings found = check(world);
		if (found.missing().isEmpty() && Files.notExists(config, LinkOption.NOFOLLOW_LINKS)) return found;
		Config.Loaded settings = Config.load(config);
		List<String> listed = settings.config().confirmedMissingMods();
		List<Missing> confirmed = found.missing().stream().filter(one -> listed.contains(one.id())).toList();
		List<Missing> missing = found.missing().stream().filter(one -> !listed.contains(one.id())).toList();
		List<String> spent = new ArrayList<>(listed);
		found.missing().forEach(one -> spent.remove(one.id()));
		return new Findings(missing, found.damaged(), confirmed, found.damaged() == null ? spent : List.of(), settings.warnings(), found.unread());
	}

	/**
	 * Adds this launch's mods to a world that is about to load, before they can write into it. The missing ones stay
	 * listed until it has loaded: a start that fails must not use up the warning.
	 */
	public void starting(Path world) throws IOException {
		WorldRecord now = new WorldRecord(mods.mods());
		try {
			now = now.and(WorldRecord.read(world));
		} catch (JsonException e) {
			// The player or the owner went on without it.
		}
		now.write(world);
	}

	/** Lists exactly this launch's mods in a world that has loaded: what the others left in it is gone. */
	public void started(Path world) throws IOException {
		new WorldRecord(mods.mods()).write(world);
	}
}
