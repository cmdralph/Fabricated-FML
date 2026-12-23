package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A fluid as a Fabric mod has it: of no NeoForge mod's name, without a word on boats, and in the game's tag of water. On
 * NeoForge itself a boat sinks in it.
 */
@EventBusSubscriber(modid = OnFabric.ID)
public final class BoatCheck {
	private static final Logger LOGGER = LoggerFactory.getLogger(OnFabric.ID);
	private static final Identifier BRINE = Identifier.fromNamespaceAndPath(OnFabric.ID + "_sea", "brine");
	private static final int HEIGHT = 250;

	private BoatCheck() {
	}

	@SubscribeEvent
	public static void register(RegisterEvent event) {
		event.register(Registries.FLUID, BRINE, () -> new BaseFlowingFluid(Fluid.Properties.of(), () -> (LiquidBlock) brine()));
		event.register(Registries.BLOCK, BRINE, () -> new LiquidBlock((BaseFlowingFluid) BuiltInRegistries.FLUID.getValue(BRINE),
				BlockBehaviour.Properties.ofFullCopy(Blocks.WATER).setId(ResourceKey.create(Registries.BLOCK, BRINE))));
	}

	private static Block brine() {
		return BuiltInRegistries.BLOCK.getValue(BRINE);
	}

	@SubscribeEvent
	public static void started(ServerStartedEvent event) {
		ServerLevel level = event.getServer().overworld();
		double water = sinks(level, Blocks.WATER);
		double brine = sinks(level, brine());
		double air = sinks(level, Blocks.AIR);
		if (water > air + 0.01 && Math.abs(water - brine) < 0.001) LOGGER.info("[{}] PASS boat", OnFabric.ID);
		else LOGGER.error("[{}] FAIL boat: it moved by {} in the fluid, {} in water and {} in air", OnFabric.ID, brine, water, air);
	}

	/** How a boat moves up or down in its first tick, dipped in a block. */
	private static double sinks(ServerLevel level, Block block) {
		BlockPos pos = level.getRespawnData().pos().atY(HEIGHT);
		level.getChunk(pos);
		level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
		@SuppressWarnings("unchecked")
		var type = (EntityType<Boat>) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("oak_boat"));
		Boat boat = new Boat(type, level, () -> Items.OAK_BOAT);
		if (boat.canBoatInFluid(brine().defaultBlockState().getFluidState().typeHolder())) throw new IllegalStateException("The fluid says it carries boats");
		boat.setPos(pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5);
		boat.tick();
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		return boat.getDeltaMovement().y;
	}
}
