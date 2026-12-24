package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.forge.network.OtherClients;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagManager;
import net.minecraftforge.registries.RegistryManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge puts a registry's namespace in front of its tags' folder, the game doesn't, and Fabric mods ship their tags where the
 * game looks. So only the registries of Forge and of its mods get Forge's folder.
 */
@Mixin(TagManager.class)
abstract class TagManagerMixin {
	@ModifyReturnValue(method = "getTagDir", at = @At("RETURN"))
	private static String ffml$forgesFolder(String folder, ResourceKey<? extends Registry<?>> registry) {
		ResourceLocation name = registry.location();
		// The game's own folders, some of which are not the registry's name.
		if (name.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)) return folder;
		// A mod of Forge's may add a registry of the game's kind, which Forge's own manager doesn't know.
		boolean forges = RegistryManager.ACTIVE.getRegistry(name) != null || OtherClients.isForgesOrItsMods(name);
		return forges ? "tags/" + name.getNamespace() + "/" + name.getPath() : folder;
	}
}
