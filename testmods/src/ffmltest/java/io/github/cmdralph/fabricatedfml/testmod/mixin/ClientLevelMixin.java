package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.Builders;
import io.github.cmdralph.fabricatedfml.testmod.ButtonCheck;
import io.github.cmdralph.fabricatedfml.testmod.Checks;
import io.github.cmdralph.fabricatedfml.testmod.CommandCheck;
import io.github.cmdralph.fabricatedfml.testmod.HudCheck;
import io.github.cmdralph.fabricatedfml.testmod.JoinCheck;
import io.github.cmdralph.fabricatedfml.testmod.KeyCheck;
import io.github.cmdralph.fabricatedfml.testmod.ModelCheck;
import io.github.cmdralph.fabricatedfml.testmod.ModelKindCheck;
import io.github.cmdralph.fabricatedfml.testmod.ParticleCheck;
import io.github.cmdralph.fabricatedfml.testmod.PayloadCheckClient;
import io.github.cmdralph.fabricatedfml.testmod.RenderCheck;
import io.github.cmdralph.fabricatedfml.testmod.SectionCheck;
import io.github.cmdralph.fabricatedfml.testmod.SpriteCheck;
import io.github.cmdralph.fabricatedfml.testmod.StandaloneCheck;
import io.github.cmdralph.fabricatedfml.testmod.TagUpdateCheck;
import io.github.cmdralph.fabricatedfml.testmod.TintCheck;
import io.github.cmdralph.fabricatedfml.testmod.TransitionCheck;
import java.util.function.BooleanSupplier;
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

	@Inject(method = "tick", at = @At("TAIL"))
	private void ffmltest$tick(BooleanSupplier haveTime, CallbackInfo info) {
		ClientLevel level = (ClientLevel) (Object) this;
		TransitionCheck.tick(level);
		if (level.dimension() != Level.OVERWORLD) return;
		if (ffmltest$ticks == 0) {
			Checks.mixin(level, minecraft.level == level ? null
					: "the shadowed client is not in the level that ticks");
			Checks.registry(level);
			Checks.access(level);
			Checks.added(level);
			Checks.members(level);
			Checks.enums(level);
			Builders.check(level);
			Checks.tags(level);
			KeyCheck.check(level);
			ButtonCheck.check(level);
			CommandCheck.check(level);
			TagUpdateCheck.check(level);
			SpriteCheck.pixel(level);
			StandaloneCheck.check(level);
			ModelKindCheck.check(level);
			TintCheck.check(level);
			ParticleCheck.check(level);
		}
		JoinCheck.clientTick();
		PayloadCheckClient.tick(level);
		if (++ffmltest$ticks == Checks.CLIENT_TICKS) {
			SectionCheck.check(level); // the sections around the player have been built by now
			HudCheck.check(level);
			RenderCheck.check(level);
			ModelCheck.check(level);
			Checks.done(level);
		}
	}
}
