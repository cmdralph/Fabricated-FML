package io.github.cmdralph.fabricatedfml.neoforge.mixin.movement;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.neoforged.neoforge.common.NeoForgeMod;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NeoForge's gliding attribute lets an entity glide with nothing on. The priority puts this after Fabric API's events at the
 * same place, so that their refusal still holds.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
abstract class GlidingMixin {
	@Inject(method = "canGlide()Z", cancellable = true, at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
			target = "Lnet/minecraft/world/entity/EquipmentSlot;VALUES:Ljava/util/List;"))
	private void ffml$byAttribute(CallbackInfoReturnable<Boolean> cir) {
		AttributeInstance flight = ((LivingEntity) (Object) this).getAttribute(NeoForgeMod.GLIDING_FLIGHT);

		if (flight != null && flight.getValue() > 0) {
			cir.setReturnValue(true);
		}
	}
}
