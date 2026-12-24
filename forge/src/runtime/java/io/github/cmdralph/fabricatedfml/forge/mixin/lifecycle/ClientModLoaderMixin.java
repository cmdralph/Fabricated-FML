package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import java.util.concurrent.Executor;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.cmdralph.fabricatedfml.forge.LoadStage;
import io.github.cmdralph.fabricatedfml.forge.Registration;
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

	/**
	 * The last of Forge's loading, with its inter-mod messages and the end of loading, during which Forge has the game's
	 * registries open still. It comes after a load stage whose failure Forge keeps for its screen, too. On a later reload
	 * there is nothing to close.
	 */
	@WrapMethod(method = "finishModLoading")
	private static void ffml$thenClose(ModWorkManager.DrivenExecutor syncExecutor, Executor parallelExecutor, Operation<Void> stage) {
		try {
			stage.call(syncExecutor, parallelExecutor);
		} finally {
			Registration.close();
		}
	}
}
