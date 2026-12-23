package io.github.cmdralph.fabricatedfml.testmod.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.testmod.ParticleTable;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Up to 26.3 NeoForge asks for the name of the type where the game asks for its number; 26.4 has neither. */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
	@ModifyExpressionValue(method = "makeParticle", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Registry;getKey(Ljava/lang/Object;)Lnet/minecraft/resources/Identifier;"))
	private Identifier ffmltest$named(Identifier name) {
		ParticleTable.named = true;
		return name;
	}
}
