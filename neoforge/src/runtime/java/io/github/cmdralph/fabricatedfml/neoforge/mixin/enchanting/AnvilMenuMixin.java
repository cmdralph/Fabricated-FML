package io.github.cmdralph.fabricatedfml.neoforge.mixin.enchanting;

import java.lang.invoke.MethodType;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.EnchantmentSupport;
import io.github.cmdralph.fabricatedfml.neoforge.Overrides;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.neoforged.neoforge.common.CommonHooks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge's anvil: an item says which enchantments it takes, and {@code AnvilUpdateEvent} has the last word on the
 * result. A mod's own anvil may work its result out in {@code createResultInternal()}, as NeoForge's can't be replaced.
 */
@Mixin(AnvilMenu.class)
abstract class AnvilMenuMixin extends ItemCombinerMenu {
	@Unique
	private static final Overrides FFML$OWN_RESULT = new Overrides(AnvilMenu.class, "createResultInternal", MethodType.methodType(void.class));

	@Shadow
	private @Nullable String itemName;

	private AnvilMenuMixin(MenuType<?> type, int id, Inventory inventory, ContainerLevelAccess access, ItemCombinerMenuSlotDefinition slots) {
		super(type, id, inventory, access, slots);
	}

	@Shadow
	protected abstract void createResultInternal();

	@WrapMethod(method = "createResult")
	private void ffml$update(Operation<Void> original) {
		if (FFML$OWN_RESULT.get(getClass())) {
			createResultInternal();
		} else {
			original.call();
		}

		CommonHooks.onAnvilUpdate((AnvilMenu) (Object) this, inputSlots.getItem(0), inputSlots.getItem(1), resultSlots, itemName, player);
	}

	@WrapOperation(method = "createResult", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/item/enchantment/Enchantment;canEnchant(Lnet/minecraft/world/item/ItemStack;)Z"))
	private boolean ffml$supports(Enchantment enchantment, ItemStack stack, Operation<Boolean> original,
			@Local(name = "enchantmentHolder") Holder<Enchantment> holder) {
		return EnchantmentSupport.supports(enchantment, stack, holder, original);
	}
}
