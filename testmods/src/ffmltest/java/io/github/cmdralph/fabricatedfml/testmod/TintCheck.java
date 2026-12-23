package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;

/**
 * The game's water keeps its colour. NeoForge's constructors of fluid models keep the tint in a field of its own, and
 * the game asks the method it always has, so that one has to be NeoForge's too.
 */
public final class TintCheck {
	private TintCheck() {
	}

	@SuppressWarnings("deprecation") // the game's renderer asks this one, which NeoForge deprecates
	public static void check(Level level) {
		FluidModel water = Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(Fluids.WATER.defaultFluidState());
		Checks.report("tint", level, water.tintSource() != null ? null : "the model of water has no tint");
	}
}
