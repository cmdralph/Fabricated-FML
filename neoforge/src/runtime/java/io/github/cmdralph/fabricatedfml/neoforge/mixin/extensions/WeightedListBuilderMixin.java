package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.ArrayList;
import java.util.List;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game's list can only grow; biome modifiers also take entries out. NeoForge's has the same name, so both are there,
 * told apart by their types. The game fills NeoForge's, and what a Fabric mod adds to the game's comes after it.
 */
@Mixin(value = WeightedList.Builder.class, priority = 500)
abstract class WeightedListBuilderMixin<E> {
	private final List<Weighted<E>> result = new ArrayList<>();

	@SuppressWarnings("unchecked")
	@WrapOperation(method = "add(Ljava/lang/Object;I)Lnet/minecraft/util/random/WeightedList$Builder;", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableList$Builder;add(Ljava/lang/Object;)Lcom/google/common/collect/ImmutableList$Builder;"))
	private ImmutableList.Builder<?> ffml$add(ImmutableList.Builder<?> vanilla, Object entry, Operation<ImmutableList.Builder<?>> add) {
		result.add((Weighted<E>) entry);
		return vanilla;
	}

	@WrapOperation(method = "build", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableList$Builder;build()Lcom/google/common/collect/ImmutableList;"))
	private ImmutableList<?> ffml$build(ImmutableList.Builder<?> vanilla, Operation<ImmutableList<?>> build) {
		return ImmutableList.builder().addAll(result).addAll(build.call(vanilla)).build();
	}
}
