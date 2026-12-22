package io.github.cmdralph.fabricatedfml.guard.mixin;

import io.github.cmdralph.fabricatedfml.bridge.WorldGuard;
import io.github.cmdralph.fabricatedfml.guard.MissingModsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optimizing a world loads its data packs and upgrades every chunk without going through {@link WorldOpenFlowsMixin}. */
@Mixin(EditWorldScreen.class)
abstract class EditWorldScreenMixin {
	/** The player has seen the warning and wants the world optimized. */
	@Unique
	private boolean ffml$accepted;

	/** What the button Optimize World does. */
	@Shadow
	protected abstract void lambda$new$10(Minecraft minecraft, LevelStorageSource.LevelStorageAccess world, Button button);

	@Inject(method = "lambda$new$10", at = @At("HEAD"), cancellable = true)
	private void ffml$checkMods(Minecraft minecraft, LevelStorageSource.LevelStorageAccess world, Button button, CallbackInfo info) {
		if (ffml$accepted) {
			ffml$accepted = false;
			return;
		}
		WorldGuard.Findings findings = WorldGuard.get().check(world.getLevelPath(LevelResource.ROOT));
		if (findings.fine()) return;
		info.cancel();
		minecraft.setScreenAndShow(new MissingModsScreen(findings, MissingModsScreen.Action.OPTIMIZE, () -> {
			ffml$accepted = true;
			lambda$new$10(minecraft, world, button);
		}, () -> minecraft.setScreenAndShow((Screen) (Object) this)));
	}
}
