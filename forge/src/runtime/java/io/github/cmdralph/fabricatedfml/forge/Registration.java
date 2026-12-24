package io.github.cmdralph.fabricatedfml.forge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.mojang.logging.LogUtils;
import io.github.cmdralph.fabricatedfml.forge.mixin.registries.MappedRegistryAccess;
import io.github.cmdralph.fabricatedfml.forge.network.RegistryOrder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.GameData;
import net.minecraftforge.registries.RegistryManager;
import org.slf4j.Logger;

/**
 * When Forge's mods register, and who freezes the registries. On Forge its mod loading does both. Here Fabric freezes, for
 * all mods at once: Forge's mods register before that, at the point of Fabric mods, and Forge's own calls of
 * {@code MappedRegistry.freeze} come here ({@code runtime.rules}) and do nothing.
 */
public final class Registration {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final List<MappedRegistry<?>> OPENED = new ArrayList<>();
	/** What Forge's mods registered, until loading is done. The game sees to its own. */
	private static final List<Block> BLOCKS = new ArrayList<>();
	private static final List<Item> ITEMS = new ArrayList<>();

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
		int blocks = BuiltInRegistries.BLOCK.size();
		int items = BuiltInRegistries.ITEM.size();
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
		BuiltInRegistries.BLOCK.stream().skip(blocks).forEach(BLOCKS::add);
		BuiltInRegistries.ITEM.stream().skip(items).forEach(ITEMS::add);
		RegistryOrder.arrange();
	}

	/**
	 * Takes the place of {@code GameData.freezeData}, the end of Forge's mod loading. Only now Forge gives the states of
	 * blocks their values, which a mod's block may take from its config or from other mods' content.
	 */
	public static void finish() {
		BLOCKS.forEach(Registration::fill);
		ITEMS.forEach(Registration::fill);
		BLOCKS.forEach(block -> block.getStateDefinition().getPossibleStates().forEach(BlockState::initCache));
		BLOCKS.clear();
		ITEMS.clear();
		GameData.freezeData();
	}

	private static void fill(Object content) {
		if (!(content instanceof SuppliedContent supplied)) return;
		try {
			supplied.ffml$fill();
		} catch (RuntimeException missing) {
			// Forge asks only when the block or item is used, so a mod may name what isn't there.
			LOGGER.debug("The content of {} can't be told", content, missing);
		}
	}

	/** Takes the place of {@code MappedRegistry.freeze} where Forge calls it. */
	public static <T> Registry<T> keepOpen(MappedRegistry<T> registry) {
		return registry;
	}
}
