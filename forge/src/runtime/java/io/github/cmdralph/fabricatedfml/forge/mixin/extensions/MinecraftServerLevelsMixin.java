package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import java.util.Map;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge ticks the levels of an array that it makes anew only when a mod says that it has added or removed one. A Fabric mod
 * doesn't know of that: it changes the server's map, which is what the game itself ticks.
 */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerLevelsMixin {
	@Shadow
	@Final
	private Map<ResourceKey<Level>, ServerLevel> levels;
	@Shadow(remap = false)
	private ServerLevel[] worldArray;

	/** Fills the same array again as long as there are as many. */
	@ModifyReturnValue(method = "getWorldArray", at = @At("RETURN"), remap = false)
	private ServerLevel[] ffml$asTheMapSays(ServerLevel[] known) {
		int size = levels.size();
		return worldArray = levels.values().toArray(known.length == size ? known : new ServerLevel[size]);
	}
}
