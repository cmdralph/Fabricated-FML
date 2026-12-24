package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.HorseArmorItem;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge keeps the texture as a location, in another field than the game's text, which Fabric mods read. */
@Mixin(value = HorseArmorItem.class, priority = 500)
abstract class HorseArmorItemMixin {
	@Shadow
	@Final
	@Mutable
	private String texture;

	// Named in Intermediary: Forge's constructor is in no mapping. The game's hands over to it.
	@Inject(method = "<init>(ILnet/minecraft/class_2960;Lnet/minecraft/class_1792$class_1793;)V", at = @At("TAIL"), remap = false)
	private void ffml$text(int protection, ResourceLocation location, Item.Properties properties, CallbackInfo ci) {
		texture = location.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE) ? location.getPath() : location.toString();
	}
}
