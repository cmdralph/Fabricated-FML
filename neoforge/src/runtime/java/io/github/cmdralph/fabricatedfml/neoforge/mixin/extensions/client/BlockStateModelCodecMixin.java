package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.function.Function;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.BlockStateModelCodec;

/**
 * Fabric API puts codecs of its own in the place of the two that NeoForge makes here for its kinds of models: the first
 * reads a list of them, the second one or a list.
 */
@Mixin(BlockStateModel.Unbaked.class)
interface BlockStateModelCodecMixin {
	@WrapOperation(method = "<clinit>", at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;flatComapMap("
			+ "Ljava/util/function/Function;Ljava/util/function/Function;)Lcom/mojang/serialization/Codec;"), require = 2)
	private static <R, M extends BlockStateModel.Unbaked> Codec<M> readBothFormats(Codec<R> codec, Function<R, M> to,
			Function<M, DataResult<R>> from, Operation<Codec<M>> original) {
		return new BlockStateModelCodec<>(original.call(codec, to, from), codec.flatComapMap(to, from));
	}
}
