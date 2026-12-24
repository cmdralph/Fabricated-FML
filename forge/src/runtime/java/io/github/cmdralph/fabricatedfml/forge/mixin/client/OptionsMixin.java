package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraftforge.client.settings.KeyModifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge reads the key mappings' settings once more after its mods have added theirs, and nothing else then. The game's
 * reading of the file, which Fabric API injects into, does both.
 */
// Under the priority of mods' mixins, so that one can change the method this adds.
@Mixin(value = Options.class, priority = 500)
abstract class OptionsMixin {
	@Unique
	private boolean ffml$keysOnly;

	@Shadow
	@Final
	public KeyMapping[] keyMappings;

	@Shadow
	public abstract void load();

	/** Forge's added method: reads the file again, and of it only what mods added to the settings. */
	public void load(boolean keysOnly) {
		ffml$keysOnly = keysOnly;
		try {
			load();
		} finally {
			ffml$keysOnly = false;
		}
	}

	@WrapOperation(method = "load()V", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/Options;processOptions(Lnet/minecraft/client/Options$FieldAccess;)V"))
	private void ffml$processKeys(Options options, Options.FieldAccess access, Operation<Void> original) {
		if (ffml$keysOnly) ffml$readKeys(access);
		else original.call(options, access);
	}

	/** As Forge's {@code processOptionsForge}, which is private. Copyright (c) Forge Development LLC and contributors, LGPL-2.1. */
	@Unique
	private void ffml$readKeys(Options.FieldAccess access) {
		for (KeyMapping mapping : keyMappings) {
			String written = mapping.saveString()
					+ (mapping.getKeyModifier() != KeyModifier.NONE ? ":" + mapping.getKeyModifier() : "");
			String read = access.process("key_" + mapping.getName(), written);
			if (written.equals(read)) continue;
			int colon = read.indexOf(':');
			KeyModifier modifier = colon < 0 ? KeyModifier.NONE : KeyModifier.valueFromString(read.substring(colon + 1));
			mapping.setKeyModifierAndCode(modifier, InputConstants.getKey(colon < 0 ? read : read.substring(0, colon)));
		}
	}
}
