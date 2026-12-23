package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An item hears which mob wears it down; the game only passes players on. This comes before Fabric API's mixin, whose
 * own damage handlers go around the call, and so stays within it.
 */
@Mixin(value = ItemStack.class, priority = 500)
abstract class ItemStackDamageMixin {
	/** NeoForge's method. What breaks is handed on as an item up to Minecraft 26.2, then as a stack. */
	@Shadow
	public abstract void hurtAndBreak(int amount, ServerLevel level, @Nullable LivingEntity owner, Consumer<?> onBreak);

	@WrapOperation(method = "hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Consumer;)V"))
	private void ffml$owner(ItemStack stack, int amount, ServerLevel level, @Nullable ServerPlayer player, Consumer<?> onBreak,
			Operation<Void> original, @Local(argsOnly = true) LivingEntity owner) {
		if (player != null) {
			original.call(stack, amount, level, player, onBreak);
		} else {
			((ItemStackDamageMixin) (Object) stack).hurtAndBreak(amount, level, owner, onBreak);
		}
	}
}
