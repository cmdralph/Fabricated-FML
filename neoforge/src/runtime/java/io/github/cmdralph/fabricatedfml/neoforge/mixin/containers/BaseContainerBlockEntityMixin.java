package io.github.cmdralph.fabricatedfml.neoforge.mixin.containers;

import java.lang.invoke.MethodType;

import io.github.cmdralph.fabricatedfml.neoforge.Overrides;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.extensions.ContainerExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's containers put a stack in a slot through the {@code setItem} that knows of a transaction, so a mod may
 * replace that one alone. The game's two-argument method, which Fabric API changes, stays for all other containers.
 */
@Mixin(BaseContainerBlockEntity.class)
abstract class BaseContainerBlockEntityMixin {
	@Unique
	private static final Overrides FFML$OWN_SET = new Overrides(BaseContainerBlockEntity.class, "setItem",
			MethodType.methodType(void.class, int.class, ItemStack.class, boolean.class));

	/** A mod's method may call the two-argument one of its superclass, which then does the game's work. */
	@Unique
	private boolean ffml$forwarding;

	@Inject(method = "setItem(ILnet/minecraft/world/item/ItemStack;)V", at = @At("HEAD"), cancellable = true)
	private void ffml$asNeoForge(int slot, ItemStack stack, CallbackInfo ci) {
		if (ffml$forwarding || !FFML$OWN_SET.get(getClass())) {
			return;
		}

		ffml$forwarding = true;

		try {
			((ContainerExtension) this).setItem(slot, stack, false);
		} finally {
			ffml$forwarding = false;
		}

		ci.cancel();
	}
}
