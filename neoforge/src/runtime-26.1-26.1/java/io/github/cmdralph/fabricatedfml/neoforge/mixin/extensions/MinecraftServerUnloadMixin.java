package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** NeoForge's unload event for the levels of a stopping server, in the game's method that Fabric API needs kept. */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerUnloadMixin {
	@WrapOperation(method = "stopServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;close()V"))
	private void ffml$unload(ServerLevel level, Operation<Void> original) {
		NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
		original.call(level);
	}
}
