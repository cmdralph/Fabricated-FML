package io.github.cmdralph.fabricatedfml.guard.mixin;

import io.github.cmdralph.fabricatedfml.bridge.WorldGuard;
import io.github.cmdralph.fabricatedfml.guard.MissingModsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every way to play a world that exists goes through here, before the game touches it. */
@Mixin(WorldOpenFlows.class)
abstract class WorldOpenFlowsMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Final
	private LevelStorageSource levelSource;
	/** The player has seen the warning and wants the world opened. */
	@Unique
	private boolean ffml$accepted;

	@Shadow
	public abstract void openWorld(String levelId, Runnable onCancel);

	@Inject(method = "openWorld", at = @At("HEAD"), cancellable = true)
	private void ffml$checkMods(String levelId, Runnable onCancel, CallbackInfo info) {
		if (ffml$accepted) {
			ffml$accepted = false;
			return;
		}
		WorldGuard.Findings findings = WorldGuard.get().check(levelSource.getLevelPath(levelId));
		if (findings.fine()) return;
		info.cancel();
		minecraft.setScreenAndShow(new MissingModsScreen(findings, MissingModsScreen.Action.OPEN, () -> {
			ffml$accepted = true;
			openWorld(levelId, onCancel);
		}, onCancel));
	}
}
