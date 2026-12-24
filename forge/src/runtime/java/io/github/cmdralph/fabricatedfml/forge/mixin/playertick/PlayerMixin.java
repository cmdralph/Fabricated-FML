package io.github.cmdralph.fabricatedfml.forge.mixin.playertick;

import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge's player tick events, in the method that stays the game's for Fabric API's sleeping events. */
@Mixin(Player.class)
abstract class PlayerMixin {
	@Inject(method = "tick", at = @At("HEAD"))
	private void ffml$preTick(CallbackInfo info) {
		ForgeEventFactory.onPlayerPreTick((Player) (Object) this);
	}

	@Inject(method = "tick", at = @At("RETURN"))
	private void ffml$postTick(CallbackInfo info) {
		ForgeEventFactory.onPlayerPostTick((Player) (Object) this);
	}
}
