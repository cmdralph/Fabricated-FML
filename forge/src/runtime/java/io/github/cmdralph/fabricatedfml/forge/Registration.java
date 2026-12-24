package io.github.cmdralph.fabricatedfml.forge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.forge.mixin.registries.MappedRegistryAccess;
import io.github.cmdralph.fabricatedfml.forge.network.RegistryOrder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.GameData;
import net.minecraftforge.registries.RegistryManager;

/**
 * When Forge's mods register, and who freezes the registries. On Forge its mod loading does both. Here Fabric freezes, for
 * all mods at once: Forge's mods register before that, at the point of Fabric mods, and Forge's own calls of
 * {@code MappedRegistry.freeze} come here ({@code runtime.rules}) and do nothing.
 */
public final class Registration {
	private static final List<MappedRegistry<?>> OPENED = new ArrayList<>();

	private Registration() {
	}

	/**
	 * On a client Forge loads its mods after Fabric has frozen the registries. The registries of the game that Forge has no
	 * registry for, such as custom stats, stay open on Forge during setup, so they are opened again.
	 */
	@SuppressWarnings("deprecation") // unfreeze is Forge's, which marks it for mods.
	public static void open() {
		for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
			ResourceLocation name = registry.key().location();
			if (!name.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE) || RegistryManager.ACTIVE.getRegistry(name) != null) continue;
			if (registry instanceof MappedRegistry<?> mapped && ((MappedRegistryAccess) mapped).ffml$frozen()) {
				mapped.unfreeze();
				OPENED.add(mapped);
			}
		}
	}

	public static void close() {
		OPENED.forEach(MappedRegistry::freeze);
		OPENED.clear();
	}

	/** Takes the place of {@code GameData.postRegisterEvents} in Forge's mod loading. */
	public static void register() {
		int games = BuiltInRegistries.BLOCK.size();
		try {
			GameData.postRegisterEvents();
		} catch (RuntimeException failed) {
			// What the failed mod created and never registered would crash Fabric's freeze, before Forge's screen says why.
			for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
				if (!(registry instanceof MappedRegistry<?>)) continue;
				Map<?, ?> unregistered = ((MappedRegistryAccess) registry).ffml$unregistered();
				if (unregistered != null) unregistered.clear();
			}
			throw failed;
		}
		// Forge gives the states their values once all is registered; until the tags are loaded the game has done so for its own.
		BuiltInRegistries.BLOCK.stream().skip(games).forEach(block -> block.getStateDefinition().getPossibleStates().forEach(BlockState::initCache));
		RegistryOrder.arrange();
	}

	/** Takes the place of {@code MappedRegistry.freeze} where Forge calls it. */
	public static <T> Registry<T> keepOpen(MappedRegistry<T> registry) {
		return registry;
	}
}
