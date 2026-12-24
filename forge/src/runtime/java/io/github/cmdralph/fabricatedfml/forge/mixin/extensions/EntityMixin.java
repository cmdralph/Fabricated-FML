package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.util.ITeleporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's change of dimension beside the game's, which Fabric API's dimensions and events are in. A mod's entity goes
 * Forge's way, as Forge lets it override that; every other entity goes the game's, after Forge's event. The priority keeps
 * Fabric API's event at the game's returns from firing for what Forge's way has told it already.
 */
@Mixin(value = Entity.class, priority = 1100)
abstract class EntityMixin {
	/** Forge's own method, which the launcher has added by now and which keeps Forge's name. */
	@Shadow(remap = false)
	public abstract Entity changeDimension(ServerLevel destination, ITeleporter teleporter);

	@Inject(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/entity/Entity;",
			at = @At("HEAD"), cancellable = true)
	private void ffml$forgeTravel(ServerLevel destination, CallbackInfoReturnable<Entity> info) {
		Entity self = (Entity) (Object) this;

		if (!self.getClass().getName().startsWith("net.minecraft.")) {
			info.setReturnValue(changeDimension(destination, destination.getPortalForcer()));
		} else if (!ForgeHooks.onTravelToDimension(self, destination.dimension())) {
			info.setReturnValue(null);
		}
	}

	/** Forge's way, which mods call with their own teleporters, ends where Fabric API's event expects the game's to. */
	@Inject(method = "changeDimension(Lnet/minecraft/class_3218;Lnet/minecraftforge/common/util/ITeleporter;)Lnet/minecraft/class_1297;",
			remap = false, at = @At("RETURN"))
	private void ffml$changedWorld(ServerLevel destination, ITeleporter teleporter, CallbackInfoReturnable<Entity> info) {
		Entity self = (Entity) (Object) this;
		Entity there = info.getReturnValue();

		if (there != null) {
			ServerEntityWorldChangeEvents.AFTER_ENTITY_CHANGE_WORLD.invoker()
					.afterChangeWorld(self, there, (ServerLevel) self.level(), (ServerLevel) there.level());
		}
	}
}
