package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Method;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Blocks that drop what another drops, as a Fabric mod makes them: by Fabric API's copy of a block's settings, and by calling
 * {@code dropsLike} on settings that had no table. Fabric API is named by reflection, as the test mods are built without it.
 */
@SuppressWarnings("deprecation") // dropsLike is the game's, which Forge marks for mods.
final class CopiedDropsCheck {
	private static @Nullable Block torch;
	private static @Nullable Block stone;

	private CopiedDropsCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> {
			if (!event.getRegistryKey().equals(Registries.BLOCK)) return;
			// The game's wall torch drops what its standing torch does.
			torch = new Block(copy(Blocks.WALL_TORCH));
			stone = new Block(BlockBehaviour.Properties.of().noLootTable().dropsLike(Blocks.STONE));
			event.register(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "copied_torch"), () -> torch);
			event.register(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "like_stone"), () -> stone);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> started());
	}

	private static BlockBehaviour.Properties copy(Block block) {
		try {
			Class<?> settings = Class.forName("net.fabricmc.fabric.api.object.builder.v1.block.FabricBlockSettings");
			for (Method method : settings.getMethods()) {
				if (method.getName().equals("copyOf") && method.getParameterTypes()[0].isInstance(block)) {
					return (BlockBehaviour.Properties) method.invoke(null, block);
				}
			}
			throw new IllegalStateException("FabricBlockSettings copies no block");
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Fabric API's block settings can't be used", e);
		}
	}

	private static void started() {
		ResourceLocation copied = torch.getLootTable();
		ResourceLocation like = stone.getLootTable();
		boolean right = copied.equals(ResourceLocation.withDefaultNamespace("blocks/torch"))
				&& like.equals(ResourceLocation.withDefaultNamespace("blocks/stone"));
		OnFabric.report("drops", right ? null
				: "a copy of the wall torch's settings has the table " + copied + ", a block that drops like stone " + like);
	}
}
