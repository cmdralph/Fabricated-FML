package io.github.cmdralph.fabricatedfml.neoforge.mixin.standalone;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.StandaloneModels;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelDiscovery;
import net.minecraft.client.resources.model.ModelManager;
import net.neoforged.neoforge.client.model.standalone.StandaloneModelLoader;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NeoForge's part in the game's reload, which stays for Fabric API's model loading: standalone models are found with
 * the game's, beside the extra models Fabric API adds at the same place, and the manager gets them and the bakery.
 */
@Mixin(ModelManager.class)
abstract class ModelManagerMixin {
	@Shadow
	@Final
	private AtomicReference<ModelBakery> modelBakery;

	@Shadow
	private StandaloneModelLoader.BakedModels bakedStandaloneModels;

	@Inject(method = "discoverModelDependencies(Ljava/util/Map;Lnet/minecraft/client/resources/model/BlockStateModelLoader$LoadedModels;Lnet/minecraft/client/resources/model/ClientItemInfoLoader$LoadedClientInfos;)Lnet/minecraft/client/resources/model/ModelManager$ResolvedModels;", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/model/ModelDiscovery;resolve()Ljava/util/Map;"))
	private static void ffml$discover(CallbackInfoReturnable<?> info, @Local(name = "result") ModelDiscovery result) {
		StandaloneModels.discover(result);
	}

	/** Before the first field is set, so that all is in place when NeoForge tells mods of the baked models. */
	@Inject(method = "apply", at = @At(value = "FIELD", target = "Lnet/minecraft/client/resources/model/ModelManager;bakedItemStackModels:Ljava/util/Map;", opcode = Opcodes.PUTFIELD))
	private void ffml$baked(CallbackInfo info, @Local(name = "bakedModels") ModelBakery.BakingResult bakedModels) {
		modelBakery.set(StandaloneModels.bakery());
		if (bakedModels.standaloneModels() != null) bakedStandaloneModels = bakedModels.standaloneModels();
	}
}
