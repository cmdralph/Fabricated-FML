package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.function.Supplier;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;

/** A fluid with the game's own word for how strong its current is, and an answer for Fabric API on how one moves in it. */
final class Syrup extends BaseFlowingFluid {
	/** How fast it lifts who is in it. */
	static final double LIFT = 0.25;

	Syrup(Properties properties, Supplier<LiquidBlock> block) {
		super(properties, block);
	}

	@Override
	public double getFlowScale(Level level) {
		return 0.014;
	}

	/** Fabric API's question, which this mod isn't compiled against. */
	public boolean handleEntityTravelInFluid(LivingEntity entity, Vec3 input, double gravity, boolean isFalling, double oldY) {
		entity.setDeltaMovement(0, LIFT, 0);
		return true;
	}
}
