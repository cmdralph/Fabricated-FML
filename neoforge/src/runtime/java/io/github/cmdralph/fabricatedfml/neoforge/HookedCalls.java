package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.event.IModBusEvent;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/**
 * What NeoForge's changed methods of the game call in place of NeoForge, where Fabric takes the step itself or something
 * else differs here ({@code hooks.rules}). A dedicated server loads this class: client types are in
 * {@link HookedClientCalls}.
 */
public final class HookedCalls {
	/** Events of the game for mods that weren't there yet, as those for the tables of client resources; null from then on. */
	private static List<Runnable> early = new ArrayList<>();

	private HookedCalls() {
	}

	/** Fabric's entrypoint starts the mods, on a server too. */
	public static void loadServer(boolean gameTestServer) {
	}

	public static <T extends Event & IModBusEvent> void postEvent(T event) {
		synchronized (HookedCalls.class) {
			if (early != null) {
				early.add(() -> ModLoader.postEvent(event));
				return;
			}
		}
		ModLoader.postEvent(event);
	}

	/** Once, when the mods are constructed and have registered, which is when NeoForge's game reaches these events. */
	static void postEarlyEvents() {
		List<Runnable> kept;
		synchronized (HookedCalls.class) {
			kept = early;
			early = null;
		}
		kept.forEach(Runnable::run);
	}

	/** Fabric API offers the mods' own files as packs; what is left is what mods add by event. */
	public static void addModPackFinders(PackRepository repository, PackType type, boolean trusted) {
		synchronized (HookedCalls.class) {
			if (early != null) return;
		}
		ModLoader.postEvent(new AddPackFindersEvent(type, repository::addPackFinder, trusted));
	}

	/** NeoForge's own names of the mods' data packs don't exist here; callers add to the list. */
	public static List<String> modDataPacks() {
		return new ArrayList<>();
	}

	public static List<String> modDataPacksWithVanilla() {
		return new ArrayList<>(List.of("vanilla"));
	}

	/** The game always ticks its tests; NeoForge asks first, which FML's production flag would answer with no. */
	public static boolean gameTestsTick() {
		return true;
	}

	/** The game's constructor doesn't tell its two rails apart, as NeoForge's added one does. */
	public static boolean isActivatorRail(PoweredRailBlock rail) {
		return rail == Blocks.ACTIVATOR_RAIL || rail != Blocks.POWERED_RAIL && rail.isActivatorRail();
	}

	/** Fabric mods sync their registries through Fabric API, which NeoForge doesn't know of. */
	public static boolean isNonSyncedBuiltInRegistry(Registry<?> registry) {
		return false;
	}

	public static void assertIsSyncedBuiltInRegistry(ResourceKey<?> registry) {
	}

	/** Fabric API's registry sync restores the numbers itself. */
	public static void revertToFrozen() {
	}

	/** No channels were agreed with the other side, so NeoForge would only log an error. */
	public static void onConfigurationFinished(ICommonPacketListener listener) {
	}
}
