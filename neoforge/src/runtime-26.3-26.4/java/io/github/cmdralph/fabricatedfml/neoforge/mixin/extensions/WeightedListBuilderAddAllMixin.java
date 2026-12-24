package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The part of {@link WeightedListBuilderMixin} for the method that adds another list. */
@Mixin(value = WeightedList.Builder.class, priority = 500)
abstract class WeightedListBuilderAddAllMixin<E> {
	@Shadow
	public abstract WeightedList.Builder<E> add(E value, int weight);

	@SuppressWarnings("unchecked")
	@WrapOperation(method = "addAll(Lnet/minecraft/util/random/WeightedList;)Lnet/minecraft/util/random/WeightedList$Builder;", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableList$Builder;addAll(Ljava/lang/Iterable;)Lcom/google/common/collect/ImmutableList$Builder;"))
	private ImmutableList.Builder<?> ffml$addAll(ImmutableList.Builder<?> vanilla, Iterable<?> entries, Operation<ImmutableList.Builder<?>> addAll) {
		for (Object entry : entries) {
			Weighted<E> weighted = (Weighted<E>) entry;
			add(weighted.value(), weighted.weight());
		}
		return vanilla;
	}
}
