package io.github.cmdralph.fabricatedfml.neoforge.mixin.leveltick;

import java.util.function.BooleanSupplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;tick(Ljava/util/function/BooleanSupplier;)V"))
	private void ffml$tickLevel(ClientLevel level, BooleanSupplier haveTime, Operation<Void> tick) {
		EventHooks.fireLevelTickPre(level, haveTime);
		tick.call(level, haveTime);
		EventHooks.fireLevelTickPost(level, haveTime);
	}
}
