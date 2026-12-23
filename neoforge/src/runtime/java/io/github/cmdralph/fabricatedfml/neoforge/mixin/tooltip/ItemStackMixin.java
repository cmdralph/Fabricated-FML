package io.github.cmdralph.fabricatedfml.neoforge.mixin.tooltip;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import io.github.cmdralph.fabricatedfml.neoforge.ModTooltipAppenders;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.neoforged.neoforge.common.tooltip.ItemTooltipHandler;
import net.neoforged.neoforge.common.util.AttributeTooltipContext;
import net.neoforged.neoforge.common.util.AttributeUtil;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's tooltip appenders in the game's tooltip, which stays for Fabric API's changes to its lines: the ones at the
 * head and the end, the ones mods put among the component lines, each before the next of the game's lines, and NeoForge's
 * attribute lines, with their events, instead of the game's.
 */
@Mixin(ItemStack.class)
abstract class ItemStackMixin {
	@Unique
	private static final String TOOLTIP = "addDetailsToTooltip";

	@Inject(method = TOOLTIP, at = @At("HEAD"))
	private void ffml$head(Item.TooltipContext context, TooltipDisplay display, @Nullable Player player, TooltipFlag flag,
			Consumer<Component> builder, CallbackInfo info) {
		ItemTooltipHandler.addDetailsToTooltipHead((ItemStack) (Object) this, context, display, player, flag, builder);
	}

	@Inject(method = TOOLTIP, at = @At("TAIL"))
	private void ffml$tail(Item.TooltipContext context, TooltipDisplay display, @Nullable Player player, TooltipFlag flag,
			Consumer<Component> builder, CallbackInfo info, @Share("next") LocalIntRef next) {
		ffml$write(next, Integer.MAX_VALUE, context, display, player, flag, builder);
		ItemTooltipHandler.addDetailsToTooltipTail((ItemStack) (Object) this, context, display, player, flag, builder);
	}

	@WrapOperation(method = TOOLTIP, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;addToTooltip(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/item/component/TooltipDisplay;Ljava/util/function/Consumer;Lnet/minecraft/world/item/TooltipFlag;)V"))
	private void ffml$beforeComponent(ItemStack stack, DataComponentType<?> type, Item.TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag, Operation<Void> original, @Local(argsOnly = true) Player player,
			@Local(argsOnly = true) Consumer<Component> builder, @Share("next") LocalIntRef next) {
		ffml$write(next, ModTooltipAppenders.lineOf(type), context, display, player, flag, builder);
		original.call(stack, type, context, display, lines, flag);
	}

	/** The overload with a getter of its own, which only some versions have and use. */
	@ModifyArg(method = TOOLTIP, require = 0, index = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;addToTooltip(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/world/item/component/TooltipProvider$Getter;Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/item/component/TooltipDisplay;Ljava/util/function/Consumer;Lnet/minecraft/world/item/TooltipFlag;)V"))
	private DataComponentType<?> ffml$beforeGetterComponent(DataComponentType<?> type, @Local(argsOnly = true) Item.TooltipContext context,
			@Local(argsOnly = true) TooltipDisplay display, @Local(argsOnly = true) Player player, @Local(argsOnly = true) TooltipFlag flag,
			@Local(argsOnly = true) Consumer<Component> builder, @Share("next") LocalIntRef next) {
		ffml$write(next, ModTooltipAppenders.lineOf(type), context, display, player, flag, builder);
		return type;
	}

	@WrapOperation(method = TOOLTIP, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;addUnitComponentToTooltip(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/item/component/TooltipDisplay;Ljava/util/function/Consumer;)V"))
	private void ffml$beforeUnit(ItemStack stack, DataComponentType<?> type, Component line, TooltipDisplay display,
			Consumer<Component> lines, Operation<Void> original, @Local(argsOnly = true) Item.TooltipContext context,
			@Local(argsOnly = true) Player player, @Local(argsOnly = true) TooltipFlag flag,
			@Local(argsOnly = true) Consumer<Component> builder, @Share("next") LocalIntRef next) {
		ffml$write(next, ModTooltipAppenders.lineOf(type), context, display, player, flag, builder);
		original.call(stack, type, line, display, lines);
	}

	@WrapOperation(method = TOOLTIP, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;addAttributeTooltips(Ljava/util/function/Consumer;Lnet/minecraft/world/item/component/TooltipDisplay;Lnet/minecraft/world/entity/player/Player;)V"))
	private void ffml$attributes(ItemStack stack, Consumer<Component> lines, TooltipDisplay display, @Nullable Player player,
			Operation<Void> original, @Local(argsOnly = true) Item.TooltipContext context, @Local(argsOnly = true) TooltipFlag flag,
			@Local(argsOnly = true) Consumer<Component> builder, @Share("next") LocalIntRef next) {
		ffml$write(next, ModTooltipAppenders.lineOf(DataComponents.ATTRIBUTE_MODIFIERS), context, display, player, flag, builder);
		AttributeUtil.addAttributeTooltips(stack, lines, display, AttributeTooltipContext.of(player, context, display, flag));
	}

	/** The lines that ask whether their component is shown before they write. */
	@WrapOperation(method = TOOLTIP, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/TooltipDisplay;shows(Lnet/minecraft/core/component/DataComponentType;)Z"))
	private boolean ffml$beforeShown(TooltipDisplay display, DataComponentType<?> type, Operation<Boolean> original,
			@Local(argsOnly = true) Item.TooltipContext context, @Local(argsOnly = true) Player player,
			@Local(argsOnly = true) TooltipFlag flag, @Local(argsOnly = true) Consumer<Component> builder,
			@Share("next") LocalIntRef next) {
		ffml$write(next, ModTooltipAppenders.lineOf(type), context, display, player, flag, builder);
		return original.call(display, type);
	}

	/** Here the component lines end, but for the durability, which the game writes with the advanced ones. */
	@ModifyExpressionValue(method = TOOLTIP, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/TooltipFlag;isAdvanced()Z"))
	private boolean ffml$componentsEnd(boolean advanced, @Local(argsOnly = true) Item.TooltipContext context,
			@Local(argsOnly = true) TooltipDisplay display, @Local(argsOnly = true) Player player,
			@Local(argsOnly = true) TooltipFlag flag, @Local(argsOnly = true) Consumer<Component> builder,
			@Share("next") LocalIntRef next) {
		int line = advanced ? ModTooltipAppenders.lineOf(DataComponents.DAMAGE) : Integer.MAX_VALUE;
		ffml$write(next, line, context, display, player, flag, builder);
		return advanced;
	}

	@Inject(method = TOOLTIP, at = @At(value = "INVOKE", target = "Lnet/minecraft/core/DefaultedRegistry;getKey(Ljava/lang/Object;)Lnet/minecraft/resources/Identifier;"))
	private void ffml$beforeId(Item.TooltipContext context, TooltipDisplay display, @Nullable Player player, TooltipFlag flag,
			Consumer<Component> builder, CallbackInfo info, @Share("next") LocalIntRef next) {
		ffml$write(next, Integer.MAX_VALUE, context, display, player, flag, builder);
	}

	@Unique
	private void ffml$write(LocalIntRef next, int line, Item.TooltipContext context, TooltipDisplay display, @Nullable Player player,
			TooltipFlag flag, Consumer<Component> builder) {
		next.set(ModTooltipAppenders.write(next.get(), line, (ItemStack) (Object) this, context, display, player, flag, builder));
	}
}
