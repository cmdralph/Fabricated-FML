package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/** A menu whose client's copy is made from data the server sends with it: a number, or a block's place. */
final class MenuCheck {
	static final int NUMBER = 4711;
	static final BlockPos PLACE = new BlockPos(1, 2, 3);

	private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(ForgeRegistries.MENU_TYPES, FfmlTest.ID);
	static final RegistryObject<MenuType<Menu>> TYPE = MENUS.register("menu",
			() -> IForgeMenuType.create((id, inventory, data) -> data.readableBytes() == Long.BYTES
					? new Menu(id, 0, data.readBlockPos()) : new Menu(id, data.readInt(), null)));

	/** A menu without slots, which keeps what its data said. */
	static final class Menu extends AbstractContainerMenu {
		final int number;
		final @Nullable BlockPos place;

		private Menu(int id, int number, @Nullable BlockPos place) {
			super(TYPE.get(), id);
			this.number = number;
			this.place = place;
		}

		@Override
		public ItemStack quickMoveStack(Player player, int slot) {
			return ItemStack.EMPTY;
		}

		@Override
		public boolean stillValid(Player player) {
			return true;
		}
	}

	private MenuCheck() {
	}

	static void register(IEventBus modBus) {
		MENUS.register(modBus);
	}

	static void open(ServerPlayer player, boolean atPlace) {
		MenuProvider provider = new SimpleMenuProvider((id, inventory, opener) -> new Menu(id, NUMBER, null),
				Component.literal("ffmltest"));
		if (atPlace) NetworkHooks.openScreen(player, provider, PLACE);
		else NetworkHooks.openScreen(player, provider, data -> data.writeInt(NUMBER));
	}
}
