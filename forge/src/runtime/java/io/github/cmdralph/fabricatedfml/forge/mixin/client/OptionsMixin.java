package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge reads the key mappings' settings once more after its mods have added theirs, and nothing else then. The game's
 * reading of the file, which Fabric API injects into, does both.
 */
@Mixin(Options.class)
abstract class OptionsMixin {
	@Unique
	private boolean ffml$keysOnly;

	@Shadow
	public abstract void load();

	@Shadow(remap = false)
	private void processOptionsForge(Options.FieldAccess access) {
		throw new AssertionError();
	}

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
		if (ffml$keysOnly) processOptionsForge(access);
		else original.call(options, access);
	}
}
