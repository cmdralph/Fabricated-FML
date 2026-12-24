package io.github.cmdralph.fabricatedfml.guard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A world from Forge itself has no record of ours, but Forge lists the mods it was played with in its level.dat. The
 * record is written from that list before the check, so a player who brings such a world along is warned too.
 */
public final class LevelDatMods {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated-FML");
	/** What Forge lists beside the mods, and no jar brings. */
	private static final Set<String> PLATFORM = Set.of("minecraft", "forge");
	/** As many as a record may list. */
	private static final int MAX_MODS = 4096;

	private LevelDatMods() {
	}

	/** Gives a world without a record one, if its level.dat lists mods. */
	public static void record(Path world) {
		if (Files.exists(world.resolve(WorldRecord.FILE), LinkOption.NOFOLLOW_LINKS)) return;
		CompoundTag level = read(world.resolve("level.dat"));
		// The game falls back to it too.
		if (level == null) level = read(world.resolve("level.dat_old"));
		if (level == null) return;
		ListTag listed = level.getCompound("fml").getList("LoadingModList", Tag.TAG_COMPOUND);
		Map<String, WorldRecord.Mod> mods = new TreeMap<>();
		for (int i = 0; i < listed.size() && mods.size() < MAX_MODS; i++) {
			CompoundTag mod = listed.getCompound(i);
			String id = mod.getString("ModId");
			if (ModsTomlParser.isModId(id) && !PLATFORM.contains(id)) mods.put(id, new WorldRecord.Mod("", mod.getString("ModVersion"), ""));
		}
		try {
			new WorldRecord(mods).write(world);
		} catch (IOException e) {
			LOGGER.error("Could not note the mods {} lists; nothing may warn about one that is missing", world, e);
		}
	}

	/** Null for a file that isn't there or can't be read: what to do about that is the game's matter. */
	private static CompoundTag read(Path file) {
		if (!Files.isRegularFile(file)) return null;
		try {
			return NbtIo.readCompressed(file.toFile());
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not look for mods in {}", file, e);
			return null;
		}
	}
}
