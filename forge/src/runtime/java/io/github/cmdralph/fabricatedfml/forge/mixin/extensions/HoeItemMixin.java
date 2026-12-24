package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.datafixers.util.Pair;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ToolAction;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge asks the block what a hoe makes of it, and no longer the game's map, in which Fabric mods put what theirs do. An
 * entry of theirs counts once Forge's event has left the block as it is. The game's own version of the method, where no mod
 * needs Forge's, reads the map itself.
 */
@Mixin(HoeItem.class)
abstract class HoeItemMixin {
	@Shadow
	@Final
	protected static Map<Block, Pair<Predicate<UseOnContext>, Consumer<UseOnContext>>> TILLABLES;

	@Unique
	private static Map<Block, Pair<Predicate<UseOnContext>, Consumer<UseOnContext>>> ffml$games;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$noteTheGames(CallbackInfo info) {
		ffml$games = Map.copyOf(TILLABLES);
	}

	@WrapOperation(method = "useOn", require = 0, at = @At(value = "INVOKE", remap = false,
			target = "Lnet/minecraft/class_2680;getToolModifiedState(Lnet/minecraft/class_1838;Lnet/minecraftforge/common/ToolAction;Z)Lnet/minecraft/class_2680;"))
	private BlockState ffml$ofFabricMods(BlockState state, UseOnContext context, ToolAction till, boolean simulate, Operation<BlockState> original,
			@Share("tilling") LocalRef<Pair<Predicate<UseOnContext>, Consumer<UseOnContext>>> tilling) {
		Pair<Predicate<UseOnContext>, Consumer<UseOnContext>> own = TILLABLES.get(state.getBlock());

		if (own == null || own == ffml$games.get(state.getBlock()) || ffml$refuses(context.getItemInHand(), till)) {
			return original.call(state, context, till, simulate);
		}

		BlockState left = ForgeEventFactory.onToolUse(state, context, till, simulate);

		if (left == state) {
			tilling.set(own);
		}

		return left;
	}

	/** Another item may borrow a hoe's use for its own, and need not say anything to Forge. */
	@Unique
	private boolean ffml$refuses(ItemStack stack, ToolAction till) {
		return stack.getItem() == (Object) this && !stack.canPerformAction(till);
	}

	@ModifyVariable(method = "useOn", at = @At("STORE"))
	private Pair<Predicate<UseOnContext>, Consumer<UseOnContext>> ffml$till(Pair<Predicate<UseOnContext>, Consumer<UseOnContext>> forges,
			@Share("tilling") LocalRef<Pair<Predicate<UseOnContext>, Consumer<UseOnContext>>> tilling) {
		Pair<Predicate<UseOnContext>, Consumer<UseOnContext>> own = tilling.get();
		return own == null ? forges : own;
	}
}
