package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Two blocks whose block entity hands their model a number: one whose model is of the mod's own kind, and one that has
 * such a model within a composite one.
 */
final class MarkedBlocks {
	static final ModelProperty<Integer> MARK = new ModelProperty<>();
	static final int VALUE = 42;

	private static final class Marked extends Block implements EntityBlock {
		private Marked() {
			super(BlockBehaviour.Properties.of());
		}

		@Override
		public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
			return new Entity(pos, state);
		}
	}

	private static final class Entity extends BlockEntity {
		private Entity(BlockPos pos, BlockState state) {
			super(TYPE.get(), pos, state);
		}

		@Override
		public ModelData getModelData() {
			return ModelData.builder().with(MARK, VALUE).build();
		}
	}

	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
			DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, FfmlTest.ID);
	static final RegistryObject<Block> ALONE = BLOCKS.register("marked", Marked::new);
	static final RegistryObject<Block> WITHIN = BLOCKS.register("composite", Marked::new);
	private static final RegistryObject<BlockEntityType<Entity>> TYPE = ENTITIES.register("marked",
			() -> BlockEntityType.Builder.of(Entity::new, ALONE.get(), WITHIN.get()).build(null));

	private MarkedBlocks() {
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		ENTITIES.register(modBus);
	}
}
