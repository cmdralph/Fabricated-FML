package io.github.cmdralph.fabricatedfml.testmod.mixin;

import java.util.function.BooleanSupplier;

import io.github.cmdralph.fabricatedfml.testmod.Checks;
import io.github.cmdralph.fabricatedfml.testmod.ClientChecks;
import io.github.cmdralph.fabricatedfml.testmod.JoinCheck;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	/** In the overworld, which is another level after a trip to the nether. */
	@Unique
	private static int ffmltest$ticks;
	@Unique
	private static boolean ffmltest$done;

	@Inject(method = "tick", at = @At("TAIL"))
	private void ffmltest$tick(BooleanSupplier haveTime, CallbackInfo info) {
		ClientLevel level = (ClientLevel) (Object) this;
		if (level.dimension() != Level.OVERWORLD) return;
		if (ffmltest$ticks == 0) {
			Checks.mixin(level, minecraft.level == level ? null
					: "the shadowed client is not in the level that ticks");
			Checks.all(level);
		}
		JoinCheck.clientTick();
		if (++ffmltest$ticks >= Checks.CLIENT_TICKS && !ffmltest$done && ClientChecks.finish(level, ffmltest$ticks)) {
			ffmltest$done = true;
			Checks.done(level);
		}
	}
}
