package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegistryBuilder;
import net.minecraftforge.registries.RegistryManager;
import net.minecraftforge.registries.VanillaForgeRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A Forge registry of a name that the game's registries have is a view of the game's. */
@Mixin(value = RegistryManager.class, remap = false)
abstract class RegistryManagerMixin {
	@Redirect(method = "createRegistry", at = @At(value = "NEW", target = "net/minecraftforge/registries/ForgeRegistry"))
	private <V> ForgeRegistry<V> ffml$view(RegistryManager stage, ResourceLocation name, RegistryBuilder<V> builder) {
		return VanillaForgeRegistry.create(stage, name, builder);
	}
}
