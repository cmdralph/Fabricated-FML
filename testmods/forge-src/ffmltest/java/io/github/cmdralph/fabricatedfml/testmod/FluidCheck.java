package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fluids.FluidType;
import org.jetbrains.annotations.Nullable;

/**
 * What Forge asks an entity and a fluid's type: whether flowing water pushes the entity, whether one swims and drowns
 * in the mod's fluid, which a bucket pours and picks up again, and whether one can start to swim.
 */
final class FluidCheck {
	private static final TagKey<Fluid> IN_OIL = TagKey.create(Registries.FLUID, ResourceLocation.fromNamespaceAndPath(FfmlTest.ID, "oil"));

	private FluidCheck() {
	}

	/** A pig that says for itself whether a fluid pushes it. */
	private static final class Buoy extends Pig {
		private final boolean pushed;

		Buoy(ServerLevel level, BlockPos pos, boolean pushed) {
			super(EntityType.PIG, level);
			this.pushed = pushed;
			setPos(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5);
		}

		@Override
		public boolean isPushedByFluid(FluidType type) {
			return pushed;
		}

		double drift() {
			updateInWaterStateAndDoFluidPushing();
			return getDeltaMovement().x;
		}
	}

	/** A pig that says for itself whether it can start to swim where it is. */
	private static final class Swimmer extends Pig {
		private boolean can;

		Swimmer(ServerLevel level) {
			super(EntityType.PIG, level);
		}

		@Override
		public boolean canStartSwimming() {
			return can;
		}
	}

	static void check(ServerLevel level, BlockPos pos) {
		BlockState wall = Blocks.STONE.defaultBlockState();
		BlockPos from = pos.offset(-1, -1, -1);
		BlockPos to = pos.offset(2, 0, 1);
		try {
			for (BlockPos each : BlockPos.betweenClosed(from, to)) {
				level.setBlock(each, wall, Block.UPDATE_CLIENTS);
			}
			Checks.run("push", level, () -> push(level, pos));
			Checks.run("fluid", level, () -> fluid(level, pos));
			Checks.run("drown", level, () -> drown(level, pos));
			Checks.run("swimming", level, () -> swimming(level, pos.above(3)));
		} finally {
			Oil.swims = false;
			Oil.drowns = false;
			for (BlockPos each : BlockPos.betweenClosed(from, to.above())) {
				level.setBlock(each, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
			}
		}
	}

	private static @Nullable String push(ServerLevel level, BlockPos pos) {
		level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
		level.setBlock(pos.east(), Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 4), Block.UPDATE_CLIENTS);
		Buoy buoy = new Buoy(level, pos, true);
		double pushed = buoy.drift();
		Vec3 flow = level.getFluidState(pos).getFlow(level, pos);
		double held = new Buoy(level, pos, false).drift();
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		level.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		return pushed > 0 && held == 0 ? null
				: "water that is " + buoy.getFluidTypeHeight(ForgeMod.WATER_TYPE.get()) + " high on it and flows by " + flow
						+ " moved an entity it pushes by " + pushed + " and one it doesn't by " + held;
	}

	private static @Nullable String fluid(ServerLevel level, BlockPos pos) {
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		FakePlayer player = Players.fake(level, "pourer");
		player.setPos(Vec3.atBottomCenterOf(pos.above()));
		player.setXRot(90); // looking down
		ItemStack held = use(level, player, new ItemStack(Oil.BUCKET.get()));
		if (!level.getBlockState(pos).is(Oil.BLOCK.get()) || level.getFluidState(pos).getFluidType() != Oil.TYPE.get()) {
			return "the mod's bucket poured " + level.getBlockState(pos);
		}
		if (!held.is(Items.BUCKET)) return "pouring the mod's bucket left " + held;

		Pig dry = swimmer(level, pos);
		if (dry.getFluidTypeHeight(Oil.TYPE.get()) <= 0) return "a pig in the mod's fluid is not in it";
		if (dry.isSwimming()) return "a pig swims in a fluid whose type says it can't";
		if (isInTag(dry)) return "a fluid with a type of its own counts for its tag, which Forge knows only water and lava by";
		Oil.swims = true;
		if (!swimmer(level, pos).isSwimming()) return "a pig doesn't swim in a fluid whose type says it can";

		held = use(level, player, new ItemStack(Items.BUCKET));
		return held.is(Oil.BUCKET.get()) && level.getBlockState(pos).isAir() ? null
				: "a bucket picking up the mod's fluid gave " + held + " and left " + level.getBlockState(pos);
	}

	@SuppressWarnings("deprecation") // Forge has its own way to ask, and keeps the game's for water and lava.
	private static boolean isInTag(Pig pig) {
		return pig.isEyeInFluid(IN_OIL) || pig.updateFluidHeightAndDoFluidPushing(IN_OIL, 0.014);
	}

	private static @Nullable String drown(ServerLevel level, BlockPos pos) {
		Oil.swims = false;
		Oil.drowns = true;
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		if (lost(swimmer(level, pos)) != 0) return "a mob loses air in air";
		level.setBlock(pos, Oil.BLOCK.get().defaultBlockState(), Block.UPDATE_CLIENTS);
		if (lost(swimmer(level, pos)) <= 0) return "a mob loses no air in a fluid whose type drowns it";
		Oil.drowns = false;
		return lost(swimmer(level, pos)) == 0 ? null : "a mob loses air in a fluid whose type drowns nothing";
	}

	private static int lost(Pig pig) {
		return pig.getMaxAirSupply() - pig.getAirSupply();
	}

	private static @Nullable String swimming(ServerLevel level, BlockPos pos) {
		Swimmer swimmer = new Swimmer(level);
		swimmer.setPos(Vec3.atBottomCenterOf(pos));
		swimmer.setSprinting(true);
		swimmer.updateSwimming();
		if (swimmer.isSwimming()) return "a mob swims in air";
		swimmer.can = true;
		swimmer.updateSwimming();
		return swimmer.isSwimming() ? null : "a mod's mob that can start to swim anywhere didn't";
	}

	/** A pig that sprints at the place and has lived one tick there, never put into the level. */
	private static Pig swimmer(ServerLevel level, BlockPos pos) {
		Pig pig = new Pig(EntityType.PIG, level);
		pig.setPos(Vec3.atBottomCenterOf(pos));
		pig.setSprinting(true);
		pig.baseTick();
		return pig;
	}

	private static ItemStack use(ServerLevel level, FakePlayer player, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		player.gameMode.useItem(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND);
		return player.getMainHandItem();
	}
}
