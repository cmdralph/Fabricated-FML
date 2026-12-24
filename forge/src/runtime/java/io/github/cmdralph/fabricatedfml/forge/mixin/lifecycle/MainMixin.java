package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.forge.Registration;
import joptsimple.OptionSet;
import net.minecraft.server.Main;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraftforge.server.loading.ServerModLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What Forge changes in the dedicated server's start. The method stays the game's: Fabric Loader runs mods' initializers in
 * it, and Fabric API hooks into it.
 */
@Mixin(Main.class)
abstract class MainMixin {
	/** Mods load before the server's settings are read, which may name what they add. Fabric mods have loaded by now. */
	@Inject(method = "main", at = @At(value = "NEW", target = "(Ljava/nio/file/Path;)Lnet/minecraft/server/dedicated/DedicatedServerSettings;"))
	private static void ffml$loadMods(String[] args, CallbackInfo info, @Local OptionSet options) {
		if (options.has("initSettings")) return;
		Registration.prepare();
		ServerModLoader.load();
	}

	/** The registries' ids that the world was saved with, read before anything of the world is. */
	@Inject(method = "main", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;getSummary()Lnet/minecraft/world/level/storage/LevelSummary;"))
	private static void ffml$saveData(String[] args, CallbackInfo info, @Local LevelStorageSource.LevelStorageAccess access) {
		access.readAdditionalLevelSaveData();
	}
}
