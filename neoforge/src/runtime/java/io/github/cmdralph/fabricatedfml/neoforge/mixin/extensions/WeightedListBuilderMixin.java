package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla's list can only grow; biome modifiers also take entries out. */
@Mixin(value = WeightedList.Builder.class, priority = 500)
abstract class WeightedListBuilderMixin<E> {
	private final List<Weighted<E>> ffml$entries = new ArrayList<>();

	@SuppressWarnings("unchecked")
	@WrapOperation(method = "add(Ljava/lang/Object;I)Lnet/minecraft/util/random/WeightedList$Builder;", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableList$Builder;add(Ljava/lang/Object;)Lcom/google/common/collect/ImmutableList$Builder;"))
	private ImmutableList.Builder<?> ffml$add(ImmutableList.Builder<?> vanilla, Object entry, Operation<ImmutableList.Builder<?>> add) {
		ffml$entries.add((Weighted<E>) entry);
		return vanilla;
	}

	@WrapOperation(method = "build", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableList$Builder;build()Lcom/google/common/collect/ImmutableList;"))
	private ImmutableList<?> ffml$build(ImmutableList.Builder<?> vanilla, Operation<ImmutableList<?>> build) {
		return ImmutableList.copyOf(ffml$entries);
	}

	public WeightedList.Builder<E> add(Weighted<E> entry) {
		ffml$entries.add(entry);
		return ffml$self();
	}

	public WeightedList.Builder<E> addAll(Collection<Weighted<E>> entries) {
		ffml$entries.addAll(entries);
		return ffml$self();
	}

	public WeightedList.Builder<E> remove(Weighted<E> entry) {
		ffml$entries.remove(entry);
		return ffml$self();
	}

	public WeightedList.Builder<E> remove(E value) {
		return removeIf(entry -> entry.value().equals(value));
	}

	public WeightedList.Builder<E> removeIf(Predicate<Weighted<E>> filter) {
		ffml$entries.removeIf(filter);
		return ffml$self();
	}

	public List<Weighted<E>> getList() {
		return Collections.unmodifiableList(ffml$entries);
	}

	@SuppressWarnings("unchecked")
	private WeightedList.Builder<E> ffml$self() {
		return (WeightedList.Builder<E>) (Object) this;
	}
}
