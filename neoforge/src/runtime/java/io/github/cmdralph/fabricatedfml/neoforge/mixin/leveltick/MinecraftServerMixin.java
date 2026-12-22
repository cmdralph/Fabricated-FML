package io.github.cmdralph.fabricatedfml.neoforge.mixin.leveltick;

import java.util.function.BooleanSupplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
	@WrapOperation(method = "tickChildren", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerLevel;tick(Ljava/util/function/BooleanSupplier;)V"))
	private void ffml$tickLevel(ServerLevel level, BooleanSupplier haveTime, Operation<Void> tick) {
		EventHooks.fireLevelTickPre(level, haveTime);
		tick.call(level, haveTime);
		EventHooks.fireLevelTickPost(level, haveTime);
	}
}
