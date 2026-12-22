package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceManagerRegistryLoadTask;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.flag.FeatureFlags;
import net.neoforged.neoforge.common.conditions.ConditionContext;
import net.neoforged.neoforge.common.conditions.ConditionalOps;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.DataPacks;

/** Gives the conditions of an entry the registries and tags they may ask for. */
@Mixin(ResourceManagerRegistryLoadTask.class)
abstract class ResourceManagerRegistryLoadTaskMixin {
	@Shadow
	@Final
	private ResourceManager resourceManager;

	@ModifyExpressionValue(method = "/^lambda\\$load\\$/", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/core/HolderGetter$Provider;createSerializationContext(Lcom/mojang/serialization/DynamicOps;)Lnet/minecraft/resources/RegistryOps;"))
	private RegistryOps<JsonElement> ffml$conditions(RegistryOps<JsonElement> ops, @Local(argsOnly = true) HolderGetter.Provider registries) {
		return new ConditionalOps<>(ops, new ConditionContext(DataPacks.tags(resourceManager), registries, FeatureFlags.VANILLA_SET));
	}
}
