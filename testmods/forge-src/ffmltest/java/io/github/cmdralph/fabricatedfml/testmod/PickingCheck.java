package io.github.cmdralph.fabricatedfml.testmod;

import io.github.cmdralph.fabricatedfml.testmod.mixin.MinecraftAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Picking the mod's block takes what the block says, which the player carries elsewhere in the hotbar. */
final class PickingCheck {
	private PickingCheck() {
	}

	static void register() {
		ClientChecks.once("picking", PickingCheck::pick);
	}

	private static @Nullable String pick(Minecraft minecraft, ClientLevel level) {
		BlockPos pos = ClientChecks.besideEyes(minecraft, 2);
		Inventory inventory = minecraft.player.getInventory();
		int selected = inventory.selected;
		int other = (selected + 1) % 9;
		ItemStack held = inventory.getItem(selected);
		ItemStack kept = inventory.getItem(other);
		HitResult looked = minecraft.hitResult;
		var placed = ClientChecks.Placed.place(level, pos, Porous.BLOCK.get().defaultBlockState());
		try {
			inventory.setItem(selected, ItemStack.EMPTY);
			inventory.setItem(other, new ItemStack(FfmlTest.TOKEN.get()));
			minecraft.hitResult = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
			((MinecraftAccess) minecraft).ffmltest$pickBlock();
			return inventory.selected == other ? null
					: "picking the block chose the slot " + inventory.selected + ", not the one with what the block names, " + other;
		} finally {
			placed.undo();
			minecraft.hitResult = looked;
			inventory.selected = selected;
			inventory.setItem(selected, held);
			inventory.setItem(other, kept);
			// A creative player's pick has told the server of the slot.
			if (minecraft.gameMode.hasInfiniteItems()) minecraft.gameMode.handleCreativeModeItemAdd(kept, 36 + other);
		}
	}
}
