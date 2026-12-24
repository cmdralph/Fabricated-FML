package io.github.cmdralph.fabricatedfml.testmod;

import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

/** The client's side of the network checks, and its handlers of the server's messages. */
final class NetworkClient {
	/** A step gives up after this and reports what it still waits for. */
	private static final int PATIENCE = 150;
	private static final Set<String> WAYS = Set.of("player", "all", "tracking");

	private static final Set<String> NOTICES = new TreeSet<>(); // the client's thread only, as what follows
	private static @Nullable String pong;
	private static boolean ponged;
	private static @Nullable String large;
	private static boolean largeCame;
	private static MenuCheck.@Nullable Menu firstMenu;

	private NetworkClient() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, FMLClientSetupEvent.class,
				event -> event.enqueueWork(() -> MenuScreens.register(MenuCheck.TYPE.get(), MenuScreen::new)));
		modBus.addListener(EventPriority.NORMAL, false, EntityRenderersEvent.RegisterRenderers.class,
				event -> event.registerEntityRenderer(Carrier.TYPE.get(), NoopRenderer::new));
		ClientChecks.once("login", (minecraft, level) -> LoginCheck.onClient());
		ClientChecks.step("payload", NetworkClient::payloads);
		ClientChecks.step("eventchannel", NetworkClient::events);
		ClientChecks.step("menu", NetworkClient::menus);
		ClientChecks.step("spawn", NetworkClient::spawn);
		ClientChecks.once("serverconfig", NetworkClient::config);
	}

	static void pong(Net.Pong reply, Supplier<NetworkEvent.Context> source) {
		NetworkEvent.Context context = source.get();
		context.setPacketHandled(true);
		NetworkDirection direction = context.getDirection();
		context.enqueueWork(() -> {
			ponged = true;
			pong = reply.number() != 2 ? "the reply carries " + reply.number()
					: direction != NetworkDirection.PLAY_TO_CLIENT ? "the reply came as " + direction
					: Minecraft.getInstance().isSameThread() ? null : "the work was not run on the client's thread";
		});
	}

	static void notice(Net.Notice notice) {
		NOTICES.add(Minecraft.getInstance().isSameThread() ? notice.way() : notice.way() + " off the client's thread");
	}

	static void large(Net.Large message) {
		largeCame = true;
		large = Arrays.equals(message.data(), Net.pattern()) ? null
				: "what arrived has " + message.data().length + " bytes that differ from those sent";
	}

	/** A ping with a reply, what comes with it, and what each side knows of the other's channel. */
	private static boolean payloads(Minecraft minecraft, ClientLevel level, int tick) {
		Connection connection = minecraft.getConnection().getConnection();
		if (tick == 0) {
			Checks.run("channel", level, () -> Net.ASKED_ON_CLIENT.contains(Net.VERSION)
					&& Net.CHANNEL.isRemotePresent(connection) ? null
					: "the client was asked about the server's versions " + Net.ASKED_ON_CLIENT
							+ " and says the server has the channel: " + Net.CHANNEL.isRemotePresent(connection));
			NOTICES.clear();
			ponged = false;
			largeCame = false;
			// A payload nothing on the server receives. It has to be left alone: what follows would not arrive otherwise.
			connection.send(new ServerboundCustomPayloadPacket(FfmlTest.id("unheard"),
					new FriendlyByteBuf(Unpooled.buffer())));
			Net.CHANNEL.sendToServer(new Net.Ping(1));
		}
		if (!(ponged && largeCame && NOTICES.containsAll(WAYS)) && tick < PATIENCE) return false;
		Checks.report("payload", level, !ponged ? "no reply to the ping came" : pong != null ? pong
				: NOTICES.equals(WAYS) ? null : "of " + WAYS + " the notices came as " + NOTICES);
		Checks.report("large", level, largeCame ? large : "it never came");
		return true;
	}

	private static boolean events(Minecraft minecraft, ClientLevel level, int tick) {
		Connection connection = minecraft.getConnection().getConnection();
		if (tick == 0) {
			RawCheck.forget();
			connection.send(RawCheck.packet(NetworkDirection.PLAY_TO_SERVER, RawCheck.ASKED));
		}
		int answer = RawCheck.answer();
		if (answer == 0 && tick < PATIENCE) return false;
		Checks.report("eventchannel", level, answer != RawCheck.ANSWERED ? "the server's answer is " + answer
				: RawCheck.CHANNEL.isRemotePresent(connection) ? null : "the client says the server lacks the channel");
		return true;
	}

	/** Opens the menu with a number, closes it, and opens it at a place. */
	private static boolean menus(Minecraft minecraft, ClientLevel level, int tick) {
		if (tick == 0) {
			firstMenu = null;
			Net.CHANNEL.sendToServer(new Net.Request(Net.Wish.MENU_WITH_NUMBER));
		}
		if (!(minecraft.screen instanceof MenuScreen screen)) {
			if (tick < PATIENCE) return false;
			Checks.report("menu", level, "no screen came for the menu " + (firstMenu == null ? "with a number" : "at a place"));
			return true;
		}
		MenuCheck.Menu menu = screen.getMenu();
		minecraft.player.closeContainer();
		if (firstMenu == null) {
			firstMenu = menu;
			Net.CHANNEL.sendToServer(new Net.Request(Net.Wish.MENU_AT_PLACE));
			return false;
		}
		Checks.report("menu", level, firstMenu.number != MenuCheck.NUMBER ? "the menu's data gave " + firstMenu.number
				: MenuCheck.PLACE.equals(menu.place) ? null : "the menu at a place got " + menu.place);
		return true;
	}

	private static boolean spawn(Minecraft minecraft, ClientLevel level, int tick) {
		if (tick == 0) Net.CHANNEL.sendToServer(new Net.Request(Net.Wish.SPAWN));
		Carrier carrier = null;
		for (Entity entity : level.entitiesForRendering()) {
			if (entity instanceof Carrier found) carrier = found;
		}
		if (carrier == null && tick < PATIENCE) return false;
		Checks.report("spawn", level, carrier == null ? "the entity never came"
				: carrier.number == Carrier.NUMBER ? null : "the spawn data gave " + carrier.number);
		Net.CHANNEL.sendToServer(new Net.Request(Net.Wish.DISCARD));
		return true;
	}

	/**
	 * The server's value of a SERVER config. Against a server in the same process that is the same object, so what a
	 * server over the network has to send is a check of its own.
	 */
	private static @Nullable String config(Minecraft minecraft, ClientLevel level) {
		int value = SharedConfigCheck.value();
		String problem = value == SharedConfigCheck.SERVERS ? null
				: "the client reads " + value + ", the server has " + SharedConfigCheck.SERVERS;
		if (!minecraft.isLocalServer()) {
			Checks.report("configsync", level, SharedConfigCheck.reloaded() ? problem : "the server's config never came");
		}
		return problem;
	}

	/** Lets the game go on: a screen that pauses it would stop the server of a singleplayer world. */
	private static final class MenuScreen extends Screen implements MenuAccess<MenuCheck.Menu> {
		private final MenuCheck.Menu menu;

		private MenuScreen(MenuCheck.Menu menu, Inventory inventory, Component title) {
			super(title);
			this.menu = menu;
		}

		@Override
		public MenuCheck.Menu getMenu() {
			return menu;
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}
}
