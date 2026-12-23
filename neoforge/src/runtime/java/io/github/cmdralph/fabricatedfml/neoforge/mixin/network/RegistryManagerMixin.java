package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import java.util.List;
import java.util.function.Function;

import com.mojang.logging.LogUtils;
import net.fabricmc.fabric.impl.registry.sync.RemapException;
import net.fabricmc.fabric.impl.registry.sync.RemappableRegistry;
import net.fabricmc.fabric.impl.registry.sync.RemovableIdMapper;
import net.minecraft.core.IdMapper;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.registries.RegistryManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Registries take the numbers of a server that a client joins, and their own again when it leaves. NeoForge numbers a list
 * of block states of its own anew then; the game's, which stays in use here, has to follow as well.
 */
@Mixin(value = RegistryManager.class, remap = false)
abstract class RegistryManagerMixin {
	/**
	 * Fabric API puts back what it numbered for a server too, and tells Fabric's mods what each number becomes. It has to come
	 * first: after NeoForge there is nothing left to change, and they would keep the server's numbers.
	 */
	@Inject(method = "revertToFrozen()V", at = @At("HEAD"))
	private static void ffml$fabricFirst(CallbackInfo info) {
		for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
			if (!(registry instanceof RemappableRegistry numbered)) continue;
			try {
				numbered.unmap();
			} catch (RemapException e) {
				LogUtils.getLogger().warn("Fabric's mods aren't told the numbers of {} after leaving a server", registry.key().identifier(), e);
			}
		}
	}

	@Inject(method = "applySnapshot(Ljava/util/Map;Z)Ljava/util/Set;", at = @At("RETURN"))
	private static void ffml$states(CallbackInfoReturnable<?> info) {
		ffml$number(BuiltInRegistries.BLOCK, Block.BLOCK_STATE_REGISTRY, block -> block.getStateDefinition().getPossibleStates());
		ffml$number(BuiltInRegistries.FLUID, Fluid.FLUID_STATE_REGISTRY, fluid -> fluid.getStateDefinition().getPossibleStates());
	}

	@Unique
	private static <T, S> void ffml$number(Registry<T> registry, IdMapper<S> states, Function<T, List<S>> of) {
		((RemovableIdMapper<?>) states).fabric_clear();
		// In the order of their numbers, without those that have none.
		for (T entry : registry) of.apply(entry).forEach(states::add);
	}
}
