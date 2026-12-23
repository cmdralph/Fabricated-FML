package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import net.minecraft.server.packs.repository.Pack;

/**
 * Has the resources of each of NeoForge's mods replace those of the mods that load before it, as NeoForge does. Fabric API
 * goes by the mods' ids.
 */
public final class ModPacks {
	private static final List<String> ORDER = LaunchState.get().packs();

	private ModPacks() {
	}

	/** Leaves the places of all other packs as they are. */
	public static List<Pack> inOrder(List<Pack> packs) {
		Iterator<Pack> ours = packs.stream().filter(ModPacks::isOurs).sorted(Comparator.comparingInt(pack -> ORDER.indexOf(pack.getId())))
				.toList().iterator();
		return packs.stream().map(pack -> isOurs(pack) ? ours.next() : pack).toList();
	}

	private static boolean isOurs(Pack pack) {
		return ORDER.contains(pack.getId());
	}
}
