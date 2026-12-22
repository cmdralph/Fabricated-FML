package io.github.cmdralph.fabricatedfml.guard.mixin;

import java.io.IOException;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.bridge.WorldGuard;
import io.github.cmdralph.fabricatedfml.guard.Warning;
import net.minecraft.server.Main;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops a dedicated server before it reads or upgrades a world that would lose mods. */
@Mixin(Main.class)
abstract class MainMixin {
	@Inject(method = "main", cancellable = true, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;hasWorldData()Z"))
	private static void ffml$checkMods(String[] args, CallbackInfo info, @Local LevelStorageSource.LevelStorageAccess world) throws IOException {
		WorldGuard.Findings findings = WorldGuard.get().checkForServer(world.getLevelPath(LevelResource.ROOT));
		Logger logger = LoggerFactory.getLogger("Fabricated-FML");
		if (findings.fine()) {
			Warning.notes(findings).forEach(logger::warn);
			return;
		}
		logger.error(Warning.forConsole(findings));
		world.close();
		info.cancel();
	}
}
