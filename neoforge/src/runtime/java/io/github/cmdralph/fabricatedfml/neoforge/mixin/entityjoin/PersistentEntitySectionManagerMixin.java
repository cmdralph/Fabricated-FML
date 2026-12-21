package io.github.cmdralph.fabricatedfml.neoforge.mixin.entityjoin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Players are announced before they get here, see {@link ServerLevelMixin}. */
@Mixin(PersistentEntitySectionManager.class)
abstract class PersistentEntitySectionManagerMixin {
	@Inject(method = "addEntity(Lnet/minecraft/world/level/entity/EntityAccess;Z)Z", at = @At("HEAD"), cancellable = true)
	private void ffml$join(EntityAccess entity, boolean loaded, CallbackInfoReturnable<Boolean> info) {
		if (entity instanceof Entity actual && !(entity instanceof ServerPlayer)
				&& NeoForge.EVENT_BUS.post(new EntityJoinLevelEvent(actual, actual.level(), loaded)).isCanceled()) {
			info.setReturnValue(false);
		}
	}
}
