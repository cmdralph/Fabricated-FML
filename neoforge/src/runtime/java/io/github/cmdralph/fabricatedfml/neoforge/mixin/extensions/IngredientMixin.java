package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.neoforged.neoforge.common.crafting.IngredientCodecs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ingredients that a mod decides on. The members NeoForge adds for them are generated; this makes the game ask them. */
@Mixin(Ingredient.class)
abstract class IngredientMixin {
	@ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/network/codec/StreamCodec;map(Ljava/util/function/Function;Ljava/util/function/Function;)Lnet/minecraft/network/codec/StreamCodec;"))
	private static StreamCodec<RegistryFriendlyByteBuf, Ingredient> ffml$network(StreamCodec<RegistryFriendlyByteBuf, Ingredient> vanilla) {
		return IngredientCodecs.streamCodec(vanilla);
	}

	@ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/network/codec/StreamCodec;map(Ljava/util/function/Function;Ljava/util/function/Function;)Lnet/minecraft/network/codec/StreamCodec;"))
	private static StreamCodec<RegistryFriendlyByteBuf, Optional<Ingredient>> ffml$optionalNetwork(StreamCodec<RegistryFriendlyByteBuf, Optional<Ingredient>> vanilla) {
		return IngredientCodecs.optionalStreamCodec(vanilla);
	}

	@ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE",
			target = "Lcom/mojang/serialization/Codec;xmap(Ljava/util/function/Function;Ljava/util/function/Function;)Lcom/mojang/serialization/Codec;"))
	private static Codec<Ingredient> ffml$codec(Codec<Ingredient> vanilla) {
		return IngredientCodecs.codec(vanilla);
	}

	/** The functions that get the items out of an ingredient, for a side that doesn't know the mod's kind. */
	@ModifyReturnValue(method = "/^lambda\\$static\\$\\d+$/ desc=/^\\(Lnet\\/minecraft\\/world\\/item\\/crafting\\/Ingredient;\\)Lnet\\/minecraft\\/core\\/HolderSet;$/",
			at = @At("RETURN"), require = 2)
	private static HolderSet<Item> ffml$sync(HolderSet<Item> vanilla, @Local(argsOnly = true) Ingredient ingredient) {
		return ingredient.isCustom() ? ingredient.getValuesForSync() : vanilla;
	}

	/** What a set of a mod holds may not be known yet. */
	@WrapOperation(method = "<init>(Lnet/minecraft/core/HolderSet;)V", at = @At(value = "INVOKE",
			target = "Lcom/mojang/datafixers/util/Either;ifRight(Ljava/util/function/Consumer;)Lcom/mojang/datafixers/util/Either;"))
	private Either<?, ?> ffml$check(Either<?, ?> values, Consumer<?> check, Operation<Either<?, ?>> original, @Local(argsOnly = true) HolderSet<Item> set) {
		return set.isImmediatelyResolvable() ? original.call(values, check) : values;
	}

	@Inject(method = "items", at = @At("HEAD"), cancellable = true)
	private void ffml$items(CallbackInfoReturnable<Stream<Holder<Item>>> result) {
		if (ffml$self().isCustom()) result.setReturnValue(ffml$values().stream());
	}

	@Inject(method = "isEmpty", at = @At("HEAD"), cancellable = true)
	private void ffml$isEmpty(CallbackInfoReturnable<Boolean> result) {
		if (ffml$self().isCustom()) result.setReturnValue(ffml$values().isEmpty());
	}

	@Inject(method = "test(Lnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
	private void ffml$test(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
		if (ffml$self().isCustom()) result.setReturnValue(ffml$self().getCustomIngredient().test(stack));
	}

	@Inject(method = "acceptsItem(Lnet/minecraft/core/Holder;)Z", at = @At("HEAD"), cancellable = true)
	private void ffml$acceptsItem(Holder<Item> item, CallbackInfoReturnable<Boolean> result) {
		if (ffml$self().isCustom()) result.setReturnValue(ffml$values().contains(item));
	}

	@ModifyReturnValue(method = "equals", at = @At("RETURN"))
	private boolean ffml$equals(boolean vanilla, @Local(argsOnly = true) Object other) {
		return vanilla && Objects.equals(ffml$self().getCustomIngredient(), ((Ingredient) other).getCustomIngredient());
	}

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void ffml$hashCode(CallbackInfoReturnable<Integer> result) {
		if (ffml$self().isCustom()) result.setReturnValue(ffml$self().getCustomIngredient().hashCode());
	}

	@Inject(method = "display", at = @At("HEAD"), cancellable = true)
	private void ffml$display(CallbackInfoReturnable<SlotDisplay> result) {
		if (ffml$self().isCustom()) result.setReturnValue(ffml$self().getCustomIngredient().display());
	}

	private List<Holder<Item>> ffml$values() {
		return ffml$self().updateCustomIngredientValues();
	}

	private Ingredient ffml$self() {
		return (Ingredient) (Object) this;
	}
}
