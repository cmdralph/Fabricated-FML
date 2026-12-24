package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import com.mojang.realmsclient.client.RealmsClient;
import io.github.cmdralph.fabricatedfml.forge.ClientSetup;
import io.github.cmdralph.fabricatedfml.forge.Registration;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.main.GameConfig;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.loading.ClientModLoader;
import net.minecraftforge.fml.ModLoader;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What Forge changes in the client's start, each at Forge's place. The constructor and what runs once the first resources
 * are loaded stay the game's, as Fabric API's and Fabric mods' injections go there.
 */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Shadow
	private Window window;
	@Shadow
	public MouseHandler mouseHandler;
	@Shadow
	public KeyboardHandler keyboardHandler;
	@Shadow
	public ParticleEngine particleEngine;
	@Shadow
	private ReloadableResourceManager resourceManager;
	@Shadow
	private PackRepository resourcePackRepository;
	/** The screen that the game would have shown from its constructor, which Forge shows once mods have loaded. */
	@Unique
	private Runnable ffml$firstScreen;

	/** Forge listens for input only once its HUD is there. */
	@WrapWithCondition(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;setup(J)V"))
	private boolean ffml$mouseLater(MouseHandler mouse, long handle) {
		return false;
	}

	@WrapWithCondition(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyboardHandler;setup(J)V"))
	private boolean ffml$keyboardLater(KeyboardHandler keyboard, long handle) {
		return false;
	}

	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;reload()V"))
	private void ffml$loadMods(GameConfig config, CallbackInfo info) {
		Registration.prepare();
		ClientModLoader.begin((Minecraft) (Object) this, resourcePackRepository, resourceManager);
	}

	@Inject(method = "<init>", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/Minecraft;levelRenderer:Lnet/minecraft/client/renderer/LevelRenderer;"))
	private void ffml$renderStages(GameConfig config, CallbackInfo info) {
		ModLoader.get().postEvent(new RenderLevelStageEvent.RegisterStageEvent());
	}

	/** Forge builds them once mods' items are in their tabs, as its load stage ends. */
	@WrapWithCondition(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;createSearchTrees()V"))
	private boolean ffml$searchTreesLater(Minecraft game) {
		return false;
	}

	@Inject(method = "<init>", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/Minecraft;particleEngine:Lnet/minecraft/client/particle/ParticleEngine;"))
	private void ffml$particleProviders(GameConfig config, CallbackInfo info) {
		ForgeHooksClient.onRegisterParticleProviders(particleEngine);
	}

	@WrapOperation(method = "<init>", at = @At(value = "NEW",
			target = "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/renderer/entity/ItemRenderer;)Lnet/minecraft/client/gui/Gui;"))
	private Gui ffml$forgeGui(Minecraft game, ItemRenderer items, Operation<Gui> vanilla) {
		Gui gui = new ForgeGui(game);
		mouseHandler.setup(window.getWindow());
		keyboardHandler.setup(window.getWindow());
		return gui;
	}

	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateVsync(Z)V"))
	private void ffml$clientSetup(GameConfig config, CallbackInfo info) {
		ForgeHooksClient.initClientHooks((Minecraft) (Object) this, resourceManager);
		ClientSetup.begin((Minecraft) (Object) this);
	}

	@WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setScreen(Lnet/minecraft/client/gui/screens/Screen;)V"))
	private void ffml$banNoticeLater(Minecraft game, Screen screen, Operation<Void> show) {
		ffml$firstScreen = () -> show.call(game, screen);
	}

	@WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setInitialScreen("
			+ "Lcom/mojang/realmsclient/client/RealmsClient;Lnet/minecraft/server/packs/resources/ReloadInstance;"
			+ "Lnet/minecraft/client/main/GameConfig$QuickPlayData;)V"))
	private void ffml$initialScreenLater(Minecraft game, RealmsClient realms, ReloadInstance reload, GameConfig.QuickPlayData quickPlay,
			Operation<Void> show) {
		ffml$firstScreen = () -> show.call(game, realms, reload, quickPlay);
	}

	/** After the first resources are loaded. Forge shows its errors and warnings in place of the first screen. */
	@Inject(method = "lambda$new$1", at = @At("TAIL"))
	private void ffml$loaded(CallbackInfo info) {
		if (!ClientModLoader.completeModLoading()) ffml$firstScreen.run();
	}
}
