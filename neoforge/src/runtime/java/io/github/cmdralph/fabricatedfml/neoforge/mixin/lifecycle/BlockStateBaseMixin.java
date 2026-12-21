package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import io.github.cmdralph.fabricatedfml.neoforge.Registration;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
	@Inject(method = "initCache", at = @At("HEAD"), cancellable = true)
	private void ffml$postpone(CallbackInfo info) {
		if (Registration.postponeCache((BlockState) (Object) this)) info.cancel();
	}
}
