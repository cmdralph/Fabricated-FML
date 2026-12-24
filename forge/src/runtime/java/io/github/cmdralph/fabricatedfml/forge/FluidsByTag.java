package io.github.cmdralph.fabricatedfml.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fluids.FluidType;

/**
 * How deep an entity is in the fluids of a tag, and their push, with the game's numbers. Forge works that out by fluid types,
 * which says nothing of a Fabric mod's fluid that is neither water nor lava. A Forge mod's fluids are left to Forge.
 */
public final class FluidsByTag {
	/** Below this depth a current pushes less, and below this speed an entity at rest is still moved a little. */
	private static final double SHALLOW = 0.4;
	private static final double AT_REST = 0.003;
	private static final double LEAST_PUSH = AT_REST * 1.5;

	private FluidsByTag() {
	}

	/** Whether a Forge mod, or Forge itself, gave its fluid a type of its own. */
	public static boolean isForgeMods(FluidType type) {
		return !type.isAir() && !type.isVanilla();
	}

	/** Pushes the entity along and returns how deep it is in, or -1 where it touches none of the fluids. */
	public static double push(Entity entity, TagKey<Fluid> tag, double speed) {
		Level level = entity.level();
		AABB box = entity.getBoundingBox().deflate(0.001);
		int maxX = Mth.ceil(box.maxX);
		int maxY = Mth.ceil(box.maxY);
		int maxZ = Mth.ceil(box.maxZ);
		boolean isPushed = entity.isPushedByFluid();
		double depth = -1;
		int currents = 0;
		Vec3 flow = Vec3.ZERO;
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

		// In the game's order: how much a current counts goes by the depth found up to it.
		for (int x = Mth.floor(box.minX); x < maxX; x++) {
			for (int y = Mth.floor(box.minY); y < maxY; y++) {
				for (int z = Mth.floor(box.minZ); z < maxZ; z++) {
					FluidState fluid = level.getFluidState(at.set(x, y, z));
					if (!fluid.is(tag) || isForgeMods(fluid.getFluidType())) continue;
					double surface = y + fluid.getHeight(level, at);
					if (surface < box.minY) continue;
					depth = Math.max(depth, surface - box.minY);
					if (!isPushed) continue;
					Vec3 current = fluid.getFlow(level, at);
					flow = flow.add(depth < SHALLOW ? current.scale(depth) : current);
					currents++;
				}
			}
		}

		if (flow.lengthSqr() > 0) {
			// A player gets the mean of the currents, any other entity a push of one strength.
			Vec3 push = (entity instanceof Player ? flow.scale(1.0 / currents) : flow.normalize()).scale(speed);
			Vec3 movement = entity.getDeltaMovement();
			boolean isAtRest = Math.abs(movement.x) < AT_REST && Math.abs(movement.z) < AT_REST;
			if (isAtRest && push.length() < LEAST_PUSH) push = push.normalize().scale(LEAST_PUSH);
			entity.setDeltaMovement(movement.add(push));
		}
		return depth;
	}
}
