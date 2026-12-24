package io.github.cmdralph.fabricatedfml.forge;

import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import net.fabricmc.fabric.api.resource.ModResourcePack;

/**
 * Has the resources of each of Forge's mods replace those of the mods that load before it, as Forge does. Fabric API goes by
 * the order of its own mod list, in the one pack that holds the resources of all mods.
 */
public final class ModPacks {
	private static final List<String> ORDER = LaunchState.get().packs();

	private ModPacks() {
	}

	/** Leaves the places of all other packs as they are. */
	public static void order(List<ModResourcePack> packs) {
		Iterator<ModResourcePack> ours = packs.stream().filter(pack -> ORDER.contains(id(pack)))
				.sorted(Comparator.comparingInt(pack -> ORDER.indexOf(id(pack)))).toList().iterator();
		packs.replaceAll(pack -> ORDER.contains(id(pack)) ? ours.next() : pack);
	}

	private static String id(ModResourcePack pack) {
		return pack.getFabricModMetadata().getId();
	}
}
