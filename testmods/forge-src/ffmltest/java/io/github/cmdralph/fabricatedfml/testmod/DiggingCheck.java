package io.github.cmdralph.fabricatedfml.testmod;

import io.github.cmdralph.fabricatedfml.testmod.mixin.GameModeAccess;
import io.github.cmdralph.fabricatedfml.testmod.mixin.ItemInHandAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * The held stack changes: only the item's own word keeps the progress of a block half broken, and spares the swap
 * animation of the hand.
 */
final class DiggingCheck {
	private DiggingCheck() {
	}

	static void register() {
		ClientChecks.once("digging", (minecraft, level) -> {
			String problem = breaking(minecraft);
			return problem != null ? problem : swapping(minecraft);
		});
	}

	private static @Nullable String breaking(Minecraft minecraft) {
		GameModeAccess game = (GameModeAccess) minecraft.gameMode;
		BlockPos position = game.ffmltest$destroyBlockPos();
		ItemStack item = game.ffmltest$destroyingItem();
		BlockPos block = new BlockPos(0, 9000, 0);
		game.ffmltest$setDestroyBlockPos(block);
		game.ffmltest$setDestroyingItem(new ItemStack(Content.STICKY.get()));
		boolean kept = game.ffmltest$sameDestroyTarget(block);
		game.ffmltest$setDestroyingItem(new ItemStack(Items.DEBUG_STICK));
		boolean reset = !game.ffmltest$sameDestroyTarget(block);
		game.ffmltest$setDestroyBlockPos(position);
		game.ffmltest$setDestroyingItem(item);
		return kept && reset ? null
				: "after a change of the held stack the item that asks to go on " + (kept ? "does" : "does not")
						+ " and another " + (reset ? "does not" : "does");
	}

	private static @Nullable String swapping(Minecraft minecraft) {
		Inventory inventory = minecraft.player.getInventory();
		ItemStack held = inventory.getItem(inventory.selected);
		try {
			boolean own = takenAtOnce(minecraft, Content.STICKY.get());
			boolean plain = takenAtOnce(minecraft, Items.STICK);
			return own && !plain ? null
					: "a new stack took the old one's place in the hand " + (own ? "at once" : "slowly")
							+ " for the item that asks for that and " + (plain ? "at once" : "slowly") + " for a stick";
		} finally {
			inventory.setItem(inventory.selected, held);
		}
	}

	/** Whether the hand shows a second stack of an item in the tick it gets it, with no swap. */
	private static boolean takenAtOnce(Minecraft minecraft, Item item) {
		Inventory inventory = minecraft.player.getInventory();
		ItemInHandRenderer hand = minecraft.gameRenderer.itemInHandRenderer;
		ItemStack first = tagged(item, 1);
		ItemStack second = tagged(item, 2);
		inventory.setItem(inventory.selected, first);
		for (int i = 0; i < 10; i++) {
			hand.tick();
		}
		boolean shown = ((ItemInHandAccess) hand).ffmltest$mainHandItem() == first;
		inventory.setItem(inventory.selected, second);
		hand.tick();
		return shown && ((ItemInHandAccess) hand).ffmltest$mainHandItem() == second;
	}

	private static ItemStack tagged(Item item, int number) {
		ItemStack stack = new ItemStack(item);
		stack.getOrCreateTag().putInt("ffmltest", number);
		return stack;
	}
}
