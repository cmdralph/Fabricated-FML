package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.Objects;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.jspecify.annotations.Nullable;

/** NeoForge's hooks do for a Fabric mod's fluid what the game does by its tags. */
final class SilentFluidCheck {
	private SilentFluidCheck() {
	}

	static @Nullable String find(ServerLevel level, BlockPos pos) {
		String problem = as(level, pos, "brine", Blocks.WATER);
		if (problem == null) problem = as(level, pos, "tar", Blocks.LAVA);
		// Air is what the game takes a fluid without its tags for.
		return problem == null ? as(level, pos, "foam", Blocks.AIR) : problem;
	}

	private static @Nullable String as(ServerLevel level, BlockPos pos, String name, Block like) {
		String silent = answers(level, pos, Sea.block(name));
		String known = answers(level, pos, like);
		return Objects.equals(silent, known) ? null : name + " is " + silent + ", and " + like + " is " + known;
	}

	private static String answers(ServerLevel level, BlockPos pos, Block block) {
		Sea.fill(level, pos, 1, 3, block);
		BlockPos in = pos.below();
		FluidState fluid = level.getFluidState(in);
		BlockState farmland = Blocks.FARMLAND.defaultBlockState();
		ItemEntity item = item(level, in);
		boolean wets = farmland.canBeHydrated(level, in, fluid);
		boolean extinguishes = item.canFluidExtinguish(fluid.getType());
		PathType path = path(level, in);
		for (int i = 0; i < 2; i++) item.tick();
		Sea.fill(level, pos, 1, 3, Blocks.AIR);
		return "wetting " + wets + ", extinguishing " + extinguishes + ", " + path + " on the way, and an item in it moves by "
				+ Math.round(item.getDeltaMovement().y * 1000);
	}

	private static ItemEntity item(ServerLevel level, BlockPos pos) {
		return new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, new ItemStack(Items.NETHERITE_INGOT), 0, 0, 0);
	}

	private static PathType path(ServerLevel level, BlockPos pos) {
		var pig = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig"));
		return WalkNodeEvaluator.getPathTypeStatic((Mob) pig.create(level, EntitySpawnReason.COMMAND), pos);
	}
}
