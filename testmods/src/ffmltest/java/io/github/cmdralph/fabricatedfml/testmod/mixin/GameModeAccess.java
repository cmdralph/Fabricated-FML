package io.github.cmdralph.fabricatedfml.testmod.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface GameModeAccess {
	@Accessor("destroyBlockPos")
	BlockPos ffmltest$destroyBlockPos();

	@Accessor("destroyBlockPos")
	void ffmltest$setDestroyBlockPos(BlockPos position);

	@Accessor("destroyingItem")
	ItemStack ffmltest$destroyingItem();

	@Accessor("destroyingItem")
	void ffmltest$setDestroyingItem(ItemStack item);

	@Invoker("sameDestroyTarget")
	boolean ffmltest$sameDestroyTarget(BlockPos position);
}
