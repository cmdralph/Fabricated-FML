package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.neoforge.ModPacks;
import java.util.List;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fabric API adds the packs of mods to the selected ones in both methods. */
@Mixin(PackRepository.class)
abstract class PackRepositoryMixin {
	@Shadow
	private List<Pack> selected;

	@ModifyReturnValue(method = "rebuildSelected", at = @At("RETURN"))
	private List<Pack> ffml$inOrder(List<Pack> packs) {
		return ModPacks.inOrder(packs);
	}

	@Inject(method = "addPack", at = @At("RETURN"))
	private void ffml$inOrder(String id, CallbackInfoReturnable<Boolean> info) {
		if (info.getReturnValueZ()) selected = ModPacks.inOrder(selected);
	}
}
