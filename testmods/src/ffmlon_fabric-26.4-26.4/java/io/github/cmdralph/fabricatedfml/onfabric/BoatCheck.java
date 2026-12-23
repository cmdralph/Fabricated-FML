package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Method;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Boats in a Fabric mod's fluids do what they do in the game's water. */
final class BoatCheck {
	private static final int DEPTH = 5;
	private static final int TICKS = 200;

	private BoatCheck() {
	}

	static @Nullable String floats(ServerLevel level, BlockPos pos) {
		double water = sinks(level, pos, Blocks.WATER);
		double air = sinks(level, pos, Blocks.AIR);
		if (water <= air + 0.01) return "it moved by " + water + " in water and by " + air + " in air";
		for (String name : List.of("mud", "brine", "foam")) {
			if (!isCarried(level, pos, Sea.block(name))) return "NeoForge's boat doesn't float in " + name;
			double moved = sinks(level, pos, Sea.block(name));
			if (Math.abs(water - moved) > 0.001) return "it moved by " + moved + " in " + name + ", " + water + " in water and " + air + " in air";
		}
		if (isCarried(level, pos, Sea.block("tar"))) return "NeoForge's boat floats in tar";
		double tar = sinks(level, pos, Sea.block("tar"));
		return Math.abs(tar - air) < 0.001 ? null : "it moved by " + tar + " in tar and " + air + " in air";
	}

	/** What NeoForge asks its boats, here and in the game's methods. */
	private static boolean isCarried(ServerLevel level, BlockPos pos, Block block) {
		return boat(level, pos.getY(), pos).canBoatInFluid(block.defaultBlockState().getFluidState().typeHolder());
	}

	/** How a boat moves up or down in its first tick, dipped in a block. */
	private static double sinks(ServerLevel level, BlockPos pos, Block block) {
		Sea.fill(level, pos, 0, 1, block);
		Boat boat = boat(level, pos.getY() + 0.6, pos);
		boat.tick();
		Sea.fill(level, pos, 0, 1, Blocks.AIR);
		return boat.getDeltaMovement().y;
	}

	private static Boat boat(ServerLevel level, double y, BlockPos pos) {
		@SuppressWarnings("unchecked")
		var type = (EntityType<Boat>) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("oak_boat"));
		Boat boat = new Boat(type, level, () -> Items.OAK_BOAT);
		boat.setPos(pos.getX() + 0.5, y, pos.getZ() + 0.5);
		return boat;
	}

	/** One that comes from high enough is under the surface at once, and the game lifts it out again. */
	static @Nullable String falls(ServerLevel level, BlockPos pos) {
		for (double height = 5; height < 13; height += 0.5) {
			double water = ends(level, pos, height, Blocks.WATER);
			if (water < pos.getY()) return "from " + height + " blocks up it sinks in water too, to " + (water - pos.getY());
			double brine = ends(level, pos, height, Sea.block("brine"));
			if (Math.abs(water - brine) > 0.01) {
				return "from " + height + " blocks up it ends at " + (brine - pos.getY()) + " in brine and at " + (water - pos.getY()) + " in water";
			}
		}
		return null;
	}

	private static double ends(ServerLevel level, BlockPos pos, double height, Block block) {
		Sea.fill(level, pos, 2, DEPTH, block);
		Boat boat = boat(level, pos.getY() + 1 + height, pos);
		for (int i = 0; i < TICKS && boat.getY() > pos.getY() - DEPTH; i++) boat.tick();
		Sea.fill(level, pos, 2, DEPTH, Blocks.AIR);
		return boat.getY();
	}

	static @Nullable String dispensed(ServerLevel level, BlockPos pos) throws ReflectiveOperationException {
		if (!isDispensed(level, pos, Blocks.WATER)) return "a dispenser doesn't put it on water either";
		if (!isDispensed(level, pos, Sea.block("mud"))) return "a dispenser doesn't put it on mud";
		if (!isDispensed(level, pos, Sea.block("brine"))) return "a dispenser doesn't put it on brine";
		return isDispensed(level, pos, Sea.block("tar")) ? "a dispenser puts it on tar" : null;
	}

	/** Whether a dispenser beside the block gets rid of a boat as a boat. */
	private static boolean isDispensed(ServerLevel level, BlockPos pos, Block block) throws ReflectiveOperationException {
		BlockPos dispenser = pos.west();
		BlockState state = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST);
		AABB around = new AABB(pos).inflate(3);
		Sea.fill(level, pos, 0, 1, block);
		level.setBlock(dispenser, state, Block.UPDATE_CLIENTS);
		((DispenserBlockEntity) level.getBlockEntity(dispenser)).setItem(0, new ItemStack(Items.OAK_BOAT));
		Method dispense = DispenserBlock.class.getDeclaredMethod("dispenseFrom", ServerLevel.class, BlockState.class, BlockPos.class);
		dispense.setAccessible(true);
		dispense.invoke(Blocks.DISPENSER, level, state, dispenser);
		boolean used = ((DispenserBlockEntity) level.getBlockEntity(dispenser)).getItem(0).isEmpty();
		List<AbstractBoat> boats = level.getEntitiesOfClass(AbstractBoat.class, around);
		boats.forEach(AbstractBoat::discard);
		((DispenserBlockEntity) level.getBlockEntity(dispenser)).clearContent();
		level.setBlock(dispenser, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		Sea.fill(level, pos, 0, 1, Blocks.AIR);
		return used && boats.size() == 1;
	}
}
