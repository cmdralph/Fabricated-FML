package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidType;

/** An item entity that says for itself whether fluids push it, asked by their type up to 26.3. */
final class Buoy extends ItemEntity {
	private final boolean pushed;

	Buoy(Level level, double x, double y, double z, boolean pushed) {
		super(level, x, y, z, new ItemStack(Items.STICK), 0, 0, 0);
		this.pushed = pushed;
	}

	@Override
	public boolean isPushedByFluid(FluidType type) {
		return pushed;
	}

	/** How fast the fluid around it has made it go along x. */
	double drift() {
		updateFluidInteraction();
		return getDeltaMovement().x;
	}
}
