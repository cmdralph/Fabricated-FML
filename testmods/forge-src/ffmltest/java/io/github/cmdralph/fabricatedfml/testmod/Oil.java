package io.github.cmdralph.fabricatedfml.testmod;

import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.FluidType;
import net.minecraftforge.fluids.ForgeFlowingFluid;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** A fluid of the mod's: its type, the still and flowing fluid, the block and the bucket. */
final class Oil {
	private static final DeferredRegister<FluidType> TYPES =
			DeferredRegister.create(ForgeRegistries.Keys.FLUID_TYPES, FfmlTest.ID);
	private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(ForgeRegistries.FLUIDS, FfmlTest.ID);
	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);

	/** What the type answers, which the check turns on and off. */
	static volatile boolean swims;
	static volatile boolean drowns;

	static final RegistryObject<FluidType> TYPE =
			TYPES.register("oil", () -> new FluidType(FluidType.Properties.create()) {
				@Override
				public boolean canSwim(Entity entity) {
					return swims;
				}

				@Override
				public boolean canDrownIn(LivingEntity entity) {
					return drowns;
				}

				@Override
				public void initializeClient(Consumer<IClientFluidTypeExtensions> consumer) {
					consumer.accept(OverlayCheck.oil());
				}
			});
	static final RegistryObject<FlowingFluid> STILL =
			FLUIDS.register("oil", () -> new ForgeFlowingFluid.Source(properties()));
	private static final RegistryObject<FlowingFluid> FLOWING =
			FLUIDS.register("flowing_oil", () -> new ForgeFlowingFluid.Flowing(properties()));
	static final RegistryObject<LiquidBlock> BLOCK = BLOCKS.register("oil",
			() -> new LiquidBlock(STILL, BlockBehaviour.Properties.of().noCollission().noLootTable()));
	static final RegistryObject<BucketItem> BUCKET =
			ITEMS.register("oil_bucket", () -> new BucketItem(STILL, new Item.Properties().stacksTo(1)));

	private Oil() {
	}

	private static ForgeFlowingFluid.Properties properties() {
		return new ForgeFlowingFluid.Properties(TYPE, STILL, FLOWING).block(BLOCK).bucket(BUCKET);
	}

	static void register(IEventBus modBus) {
		TYPES.register(modBus);
		FLUIDS.register(modBus);
		BLOCKS.register(modBus);
		ITEMS.register(modBus);
	}
}
