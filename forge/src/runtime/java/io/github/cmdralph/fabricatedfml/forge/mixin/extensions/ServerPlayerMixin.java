package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.util.ITeleporter;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's events and revival in a player's change of dimension, which stays the game's for Fabric API. A subclass of the
 * player, as Forge's fake one, goes Forge's way, which it may override.
 */
@Mixin(value = ServerPlayer.class, priority = 1100)
abstract class ServerPlayerMixin {
	/** Forge's own method, which the launcher has added by now and which keeps Forge's name. */
	@Shadow(remap = false)
	public abstract Entity changeDimension(ServerLevel destination, ITeleporter teleporter);

	@Inject(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/entity/Entity;",
			at = @At("HEAD"), cancellable = true)
	private void ffml$travel(ServerLevel destination, CallbackInfoReturnable<Entity> info) {
		ServerPlayer self = (ServerPlayer) (Object) this;

		if (self.getClass() != ServerPlayer.class) {
			info.setReturnValue(changeDimension(destination, destination.getPortalForcer()));
		} else if (!ForgeHooks.onTravelToDimension(self, destination.dimension())) {
			info.setReturnValue(null);
		}
	}

	/** The player lives on, so what Forge attached to it is made usable again as well. */
	@WrapOperation(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/entity/Entity;",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;unsetRemoved()V"))
	private void ffml$revive(ServerPlayer self, Operation<Void> original) {
		original.call(self);
		self.reviveCaps();
	}

	@Inject(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/entity/Entity;",
			at = @At(value = "FIELD", target = "Lnet/minecraft/server/level/ServerPlayer;lastSentFood:I", shift = At.Shift.AFTER))
	private void ffml$changedDimension(ServerLevel destination, CallbackInfoReturnable<Entity> info,
			@Local ResourceKey<Level> from) {
		ForgeEventFactory.firePlayerChangedDimensionEvent((ServerPlayer) (Object) this, from, destination.dimension());
	}
}
