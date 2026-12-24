package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import org.jetbrains.annotations.Nullable;

/** What Forge's attributes change about an entity, and the attributes a mod gives its own mob. */
final class AttributeCheck {
	private AttributeCheck() {
	}

	static void check(ServerLevel level, BlockPos pos) {
		try {
			Checks.run("attributes", level, () -> problem(level, pos));
		} finally {
			Players.clear(level, pos);
		}
	}

	private static @Nullable String problem(ServerLevel level, BlockPos pos) {
		Walker walker = Walker.TYPE.get().create(level);
		if (walker == null || walker.getMaxHealth() != Walker.HEALTH) {
			return "the mod's mob has " + (walker == null ? "no body" : walker.getMaxHealth() + " health");
		}
		level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		level.setBlock(pos.below().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		level.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		double stopped = climbs(level, pos, 0);
		double climbed = climbs(level, pos, 0.5);
		if (stopped != 0 || Math.abs(climbed - 1) > 1.0E-6) {
			return "a pig walking into a block rose by " + stopped + ", and by " + climbed + " with half a block more of a step";
		}
		double falls = falls(level, pos, 0.08);
		double drifts = falls(level, pos, 0.02);
		return falls < drifts && Math.abs(falls - 4 * drifts) < 1.0E-6 ? null
				: "a pig fell by " + falls + " with the game's gravity and by " + drifts + " with a quarter of it";
	}

	/** How far up a pig gets that walks east into the block there, with that much added to its step. */
	private static double climbs(ServerLevel level, BlockPos pos, double added) {
		Pig pig = pig(level, pos, ForgeMod.STEP_HEIGHT_ADDITION.get(), added);
		pig.setOnGround(true);
		pig.move(MoverType.SELF, new Vec3(0.8, 0, 0));
		return pig.getY() - pos.getY();
	}

	/** How fast a pig in the air falls after one move under that gravity. */
	private static double falls(ServerLevel level, BlockPos pos, double gravity) {
		Pig pig = pig(level, pos.above(3), ForgeMod.ENTITY_GRAVITY.get(), gravity);
		pig.travel(Vec3.ZERO);
		return pig.getDeltaMovement().y;
	}

	private static Pig pig(ServerLevel level, BlockPos pos, Attribute attribute, double value) {
		Pig pig = new Pig(EntityType.PIG, level);
		pig.setPos(Vec3.atBottomCenterOf(pos));
		var instance = pig.getAttribute(attribute);
		if (instance == null) throw new IllegalStateException("a pig has no " + attribute.getDescriptionId());
		instance.setBaseValue(value);
		return pig;
	}
}
