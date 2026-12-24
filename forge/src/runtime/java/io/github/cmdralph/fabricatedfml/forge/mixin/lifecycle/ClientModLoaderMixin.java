package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import java.util.concurrent.Executor;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.cmdralph.fabricatedfml.forge.LoadStage;
import net.minecraftforge.client.loading.ClientModLoader;
import net.minecraftforge.fml.ModWorkManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ClientModLoader.class)
abstract class ClientModLoaderMixin {
	@Shadow
	private static boolean loadingComplete;

	@WrapMethod(method = "startModLoading")
	private static void ffml$whenOpen(ModWorkManager.DrivenExecutor syncExecutor, Executor parallelExecutor, Operation<Void> stage) {
		// Every later reload of the resources comes here too, and does nothing.
		if (loadingComplete) stage.call(syncExecutor, parallelExecutor);
		else LoadStage.run(() -> stage.call(syncExecutor, parallelExecutor));
	}
}
