package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DebugLevelSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** The debug world shows the blocks of mods too; NeoForge asks for that once all are registered. */
@Mixin(DebugLevelSource.class)
abstract class DebugLevelSourceMixin {
	@Shadow
	@Final
	@Mutable
	private static List<BlockState> ALL_BLOCKS;
	@Shadow
	@Final
	@Mutable
	private static int GRID_WIDTH;
	@Shadow
	@Final
	@Mutable
	private static int GRID_HEIGHT;

	public static void initValidStates() {
		List<BlockState> states = new ArrayList<>();
		BuiltInRegistries.BLOCK.forEach(block -> states.addAll(block.getStateDefinition().getPossibleStates()));
		ALL_BLOCKS = states;
		GRID_WIDTH = Mth.ceil(Mth.sqrt(states.size()));
		GRID_HEIGHT = Mth.ceil((float) states.size() / GRID_WIDTH);
	}
}
