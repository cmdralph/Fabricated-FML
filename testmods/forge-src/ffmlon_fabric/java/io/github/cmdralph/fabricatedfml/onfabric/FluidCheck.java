package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.EmptyFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.FluidType;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Fluids that say no {@code FluidType}, as those of a Fabric mod: one in the game's tag of water, one in no tag and one in
 * a tag of the mod's own, by which it asks whether an entity is in it.
 * Forge itself throws for them, so this mod, which it can't load, is where they can be.
 */
@SuppressWarnings("deprecation") // Asking by a tag is the game's way, which Forge marks for mods.
final class FluidCheck {
	private static final ResourceLocation BRINE = ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "brine");
	private static final ResourceLocation SLUDGE = ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "sludge");
	private static final ResourceLocation OOZE = ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "ooze");
	private static final TagKey<Fluid> IN_OOZE = TagKey.create(Registries.FLUID, OOZE);
	private static final double PUSH = 0.014;
	private static final int HEIGHT = 230;

	private static @Nullable Fluid ooze;
	private static @Nullable Block oozeBlock;

	private FluidCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> {
			event.register(Registries.FLUID, BRINE, () -> new EmptyFluid() {
			});
			event.register(Registries.FLUID, SLUDGE, () -> new EmptyFluid() {
			});
			event.register(Registries.FLUID, OOZE, () -> ooze = new Ooze());
			event.register(Registries.BLOCK, OOZE, () -> oozeBlock = new OozeBlock());
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> started(event.getServer().overworld()));
	}

	private static void started(ServerLevel level) {
		String problem = wrong(BRINE, ForgeMod.WATER_TYPE.get());
		if (problem == null) {
			problem = wrong(SLUDGE, ForgeMod.EMPTY_TYPE.get());
		}
		OnFabric.report("fluid", problem);
		OnFabric.report("fluid-tag", inOoze(level));
	}

	private static @Nullable String inOoze(ServerLevel level) {
		BlockPos pos = level.getSharedSpawnPos().atY(HEIGHT);
		level.setBlockAndUpdate(pos, oozeBlock.defaultBlockState());
		Entity pig = EntityType.PIG.create(level);
		pig.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		pig.baseTick();
		boolean seen = pig.isEyeInFluid(IN_OOZE);
		pig.setDeltaMovement(Vec3.ZERO);
		boolean touched = pig.updateFluidHeightAndDoFluidPushing(IN_OOZE, PUSH);
		boolean told = FluidAnswer.last == IN_OOZE;
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		if (!seen) return "eyes in the fluid aren't in its tag";
		// The game measures from a little above its feet.
		if (!touched || Math.abs(pig.getFluidHeight(IN_OOZE) - 1) > 0.01) return "a pig in it is " + pig.getFluidHeight(IN_OOZE) + " deep";
		if (!told) return "a mixin that looks at the answer isn't told of it";
		// Any entity but a player is pushed with the whole strength.
		if (Math.abs(pig.getDeltaMovement().x - PUSH) > 1e-9) return "the current pushes a pig by " + pig.getDeltaMovement();
		return pig.updateFluidHeightAndDoFluidPushing(IN_OOZE, PUSH) || pig.getFluidHeight(IN_OOZE) != 0 ? "a pig is still in it once it is gone" : null;
	}

	private static @Nullable String wrong(ResourceLocation id, FluidType expected) {
		Fluid fluid = ForgeRegistries.FLUIDS.getValue(id);
		FluidType type = fluid.getFluidType();
		return type == expected ? null : id + " has the type " + type + " instead of " + expected;
	}

	/** A full block of fluid that flows to the east. */
	private static final class Ooze extends EmptyFluid {
		@Override
		protected boolean isEmpty() {
			return false;
		}

		@Override
		public Vec3 getFlow(BlockGetter level, BlockPos pos, FluidState state) {
			return new Vec3(1, 0, 0);
		}

		@Override
		public float getHeight(FluidState state, BlockGetter level, BlockPos pos) {
			return 1;
		}

		@Override
		public float getOwnHeight(FluidState state) {
			return 1;
		}

		@Override
		public int getAmount(FluidState state) {
			return 8;
		}
	}

	private static final class OozeBlock extends Block {
		private OozeBlock() {
			super(BlockBehaviour.Properties.of().noCollission());
		}

		@Override
		public FluidState getFluidState(BlockState state) {
			return ooze.defaultFluidState();
		}
	}
}
