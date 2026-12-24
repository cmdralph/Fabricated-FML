package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.SoundActions;
import org.jspecify.annotations.Nullable;

/** NeoForge's hooks do for a Fabric mod's fluid what the game does by its tags. */
final class SilentFluidCheck {
	private SilentFluidCheck() {
	}

	/** Each block has a place of its own, as the game remembers what mobs find at one. */
	static @Nullable String find(ServerLevel level, BlockPos pos) {
		String problem = as(level, pos.north(8), "brine", Blocks.WATER);
		if (problem == null) problem = as(level, pos, "tar", Blocks.LAVA);
		// Air is what the game takes a fluid without its tags for.
		return problem == null ? as(level, pos.south(8), "foam", Blocks.AIR) : problem;
	}

	/** One property is a word to NeoForge. */
	static @Nullable String sound(ServerLevel level, BlockPos pos) {
		SoundEvent sound = brass().getExtendedProperties().getSound(SoundActions.FLUID_VAPORIZE);
		return sound == SoundEvents.BELL_BLOCK ? null : "brass vaporizes with the sound " + sound;
	}

	/** A mod's interface goes before what we answer. */
	static @Nullable String shared(ServerLevel level, BlockPos pos) {
		AbstractBoat boat = (AbstractBoat) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("oak_boat")).create(level, EntitySpawnReason.COMMAND);
		return brass().supportsBoating(boat) ? null : "what an interface of the mod says of boats on brass is lost";
	}

	private static Fluid brass() {
		return Sea.block("brass").defaultBlockState().getFluidState().getType();
	}

	/** The game has every fluid push what is in it by its flow scale, whatever its tags. */
	static @Nullable String current(ServerLevel level, BlockPos pos) {
		BlockState syrup = Sea.block("syrup").defaultBlockState();
		level.setBlock(pos.west(), syrup, Block.UPDATE_CLIENTS);
		level.setBlock(pos, syrup.setValue(LiquidBlock.LEVEL, 1), Block.UPDATE_CLIENTS);
		ItemEntity item = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, new ItemStack(Items.STICK), 0, 0, 0);
		for (int i = 0; i < 2; i++) item.tick();
		Sea.fill(level, pos, 1, 1, Blocks.AIR);
		double moved = item.getDeltaMovement().x;
		return moved > 0 ? null : "syrup that flows east moves an item by " + moved;
	}

	/** Fabric API asks a fluid how to move who is in it. */
	static @Nullable String travel(ServerLevel level, BlockPos pos) {
		Sea.fill(level, pos, 1, 1, Sea.block("syrup"));
		Mob pig = (Mob) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig")).create(level, EntitySpawnReason.COMMAND);
		pig.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		pig.baseTick();
		pig.travel(Vec3.ZERO);
		Sea.fill(level, pos, 1, 1, Blocks.AIR);
		double moved = pig.getDeltaMovement().y;
		return Math.abs(moved - Syrup.LIFT) < 1e-6 ? null : "syrup moves a pig by " + moved + " and not by " + Syrup.LIFT;
	}

	/** What a fluid says of paths has to reach the game's own search for one. */
	static @Nullable String paths(ServerLevel level, BlockPos pos) {
		Sea.fill(level, pos, 1, 3, Sea.block("mud"));
		BlockPos beside = pos.below().east(2);
		level.setBlock(beside.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		PathType in = path(level, pos.below(), null);
		PathType edge = path(level, beside, null);
		level.setBlock(beside.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		Sea.fill(level, pos, 1, 3, Blocks.AIR);
		return in == PathType.WATER && edge == PathType.WATER_BORDER ? null : "mobs find " + in + " in mud and " + edge + " beside it";
	}

	private static @Nullable String as(ServerLevel level, BlockPos pos, String name, Block like) {
		String silent = answers(level, pos.west(4), Sea.block(name));
		String known = answers(level, pos.east(4), like);
		return silent.equals(known) ? null : name + " is " + silent + ", and " + like + " is " + known;
	}

	private static String answers(ServerLevel level, BlockPos pos, Block block) {
		Sea.fill(level, pos, 1, 3, block);
		BlockPos in = pos.below();
		BlockPos beside = in.east(2);
		level.setBlock(beside.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		FluidState fluid = level.getFluidState(in);
		ItemEntity item = new ItemEntity(level, in.getX() + 0.5, in.getY() + 0.5, in.getZ() + 0.5, new ItemStack(Items.NETHERITE_INGOT), 0, 0, 0);
		boolean wets = Blocks.FARMLAND.defaultBlockState().canBeHydrated(level, in, fluid);
		boolean extinguishes = item.canFluidExtinguish(fluid.getType());
		PathType path = path(level, in, fluid.getBlockPathType(level, in, null, false));
		PathType edge = path(level, beside, fluid.getAdjacentBlockPathType(level, in, null, PathType.WALKABLE));
		for (int i = 0; i < 2; i++) item.tick();
		level.setBlock(beside.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		Sea.fill(level, pos, 1, 3, Blocks.AIR);
		return "wetting " + wets + ", extinguishing " + extinguishes + ", " + path + " for mobs with " + edge + " beside it, and moves an item by "
				+ Math.round(item.getDeltaMovement().y * 1000);
	}

	/** @param said what the fluid says of the place, before the game looks for itself */
	private static PathType path(ServerLevel level, BlockPos pos, @Nullable PathType said) {
		var pig = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig"));
		PathType found = WalkNodeEvaluator.getPathTypeStatic((Mob) pig.create(level, EntitySpawnReason.COMMAND), pos);
		return said == null ? found : said;
	}
}
