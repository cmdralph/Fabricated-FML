package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.google.common.collect.BiMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.crafting.IIngredientSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CraftingHelper.class, remap = false)
public interface CraftingHelperAccess {
	@Accessor("ingredients")
	static BiMap<ResourceLocation, IIngredientSerializer<?>> ffml$serializers() {
		throw new AssertionError();
	}
}
