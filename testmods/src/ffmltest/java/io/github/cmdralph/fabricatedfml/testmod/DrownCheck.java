package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A mob loses air in a mod's fluid, as NeoForge has it for each that doesn't say otherwise. */
final class DrownCheck {
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FfmlTest.ID);
	static final DeferredBlock<LiquidBlock> OIL = BLOCKS.registerBlock("oil", properties -> new LiquidBlock(Oil.FLUID.get(), properties),
			() -> BlockBehaviour.Properties.ofFullCopy(Blocks.WATER));
	private static final int TICKS = 5;

	private DrownCheck() {
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		Oil.register(modBus);
	}

	static void check(ServerLevel level, BlockPos pos) {
		String problem = lost(level, pos, Blocks.AIR) != 0 ? "a pig lost air in air" : null;
		int lost = lost(level, pos, OIL.get());
		if (problem == null && lost <= 0) problem = "a pig lost no air in the mod's fluid";
		Checks.report("drown", level, problem);
	}

	/** How much air a pig loses in a few ticks in a block. */
	private static int lost(ServerLevel level, BlockPos pos, Block block) {
		var pig = (LivingEntity) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig")).create(level, EntitySpawnReason.COMMAND);
		level.setBlockAndUpdate(pos, block.defaultBlockState());
		pig.setPos(Vec3.atBottomCenterOf(pos));
		for (int i = 0; i < TICKS; i++) {
			pig.baseTick();
		}
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		return pig.getMaxAirSupply() - pig.getAirSupply();
	}
}
