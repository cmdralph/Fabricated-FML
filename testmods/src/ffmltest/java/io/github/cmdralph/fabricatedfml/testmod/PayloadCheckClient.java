package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.registries.RegisterEvent;

/** The client's half of {@link PayloadCheck}. All of it runs on the client's thread, but for the start of a reply. */
public final class PayloadCheckClient {
	/** A second in the world, by when the server knows the player. */
	private static final int START = 20;

	private static final List<Integer> PARTS = new ArrayList<>();
	private static volatile boolean greeted;
	private static int ticks;
	private static boolean spawnSeen;
	private static boolean attachmentSeen;

	private PayloadCheckClient() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(RegisterClientPayloadHandlersEvent.class, event -> {
			event.register(PayloadCheck.Greeting.TYPE, (greeting, context) -> {
				greeted = greeting.number() == 1;
				context.reply(new PayloadCheck.Greeting(2));
			});
			event.register(PayloadCheck.Ping.TYPE, HandlerThread.NETWORK, PayloadCheckClient::pong);
			event.register(PayloadCheck.Part.TYPE, PayloadCheckClient::part);
			event.register(PayloadCheck.Large.TYPE, PayloadCheckClient::large);
		});
		screenAndRenderer(modBus);
	}

	/** Up to Minecraft 26.3 NeoForge has an event for each of the two, from 26.4 on the game has a registry. */
	private static void screenAndRenderer(IEventBus modBus) {
		MenuScreens.ScreenConstructor<PayloadCheck.Menu, MenuScreen> screen = MenuScreen::new;
		EntityRendererProvider<PayloadCheck.Carrier> renderer = NoopRenderer::new;
		modBus.addListener(RegisterEvent.class, event -> {
			event.register(clientRegistry("menu_screen"), PayloadCheck.MENU.getId(), () -> screen);
			event.register(clientRegistry("entity_renderer"), PayloadCheck.CARRIER.getId(), () -> renderer);
		});
		listen(modBus, "net.neoforged.neoforge.client.event.RegisterMenuScreensEvent", event -> call(event, "register",
				MenuType.class, PayloadCheck.MENU.get(), MenuScreens.ScreenConstructor.class, screen));
		listen(modBus, "net.neoforged.neoforge.client.event.EntityRenderersEvent$RegisterRenderers", event -> call(event,
				"registerEntityRenderer", EntityType.class, PayloadCheck.CARRIER.get(), EntityRendererProvider.class, renderer));
	}

	private static ResourceKey<Registry<Object>> clientRegistry(String name) {
		return ResourceKey.create(ResourceKey.createRegistryKey(Identifier.withDefaultNamespace("client_root")),
				Identifier.withDefaultNamespace(name));
	}

	/** Does nothing where NeoForge has no event of the name. */
	private static void listen(IEventBus modBus, String event, Consumer<Event> listener) {
		try {
			listenTo(modBus, Class.forName(event).asSubclass(Event.class), listener);
		} catch (ClassNotFoundException e) {
			// The registry of the same thing takes it.
		}
	}

	private static <T extends Event> void listenTo(IEventBus modBus, Class<T> event, Consumer<Event> listener) {
		modBus.addListener(event, listener::accept);
	}

	private static void call(Event event, String method, Class<?> keyType, Object key, Class<?> valueType, Object value) {
		try {
			event.getClass().getMethod(method, keyType, valueType).invoke(event, key, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(method + " can't be called", e);
		}
	}

	public static void tick(ClientLevel level) {
		if (++ticks == START) {
			start(level);
		} else if (ticks > START) {
			watch(level);
		}
	}

	private static void start(ClientLevel level) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		Checks.report("channel", level, connection.hasChannel(PayloadCheck.Ping.TYPE)
				&& !connection.hasChannel(PayloadCheck.unheard()) ? null : "the client says the server has other channels than it has");
		// A payload nothing on the server receives. It has to be left alone: what follows would not arrive otherwise.
		connection.send(new ServerboundCustomPayloadPacket(new DiscardedPayload(Identifier.withDefaultNamespace("ffmltest_unheard"))));
		ClientPacketDistributor.sendToServer(new PayloadCheck.Ping(1));
		ClientPacketDistributor.sendToServer(new PayloadCheck.OpenMenu(false));
	}

	private static void pong(PayloadCheck.Ping pong, IPayloadContext context) {
		context.enqueueWork(() -> {
			ClientLevel level = Minecraft.getInstance().level;
			String problem = pong.number() != 2 ? "the reply carries " + pong.number()
					: Minecraft.getInstance().isSameThread() ? null : "the work was not run on the client's thread";
			Checks.report("payload", level, problem);
			Checks.report("config", level, greeted ? null : "the server's question in the configuration task did not arrive");
		});
	}

	private static void part(PayloadCheck.Part part, IPayloadContext context) {
		PARTS.add(part.number());
		if (PARTS.size() == 2) {
			Checks.report("bundle", context.player().level(), PARTS.equals(List.of(1, 2)) ? null : "the parts came as " + PARTS);
		}
	}

	private static void large(PayloadCheck.Large large, IPayloadContext context) {
		Checks.report("large", context.player().level(), Arrays.equals(large.data(), PayloadCheck.pattern()) ? null
				: "what arrived has " + large.data().length + " bytes that differ from those sent");
		context.reply(large);
	}

	/** Spawn data comes with the entity, the attachment in a payload of its own, which may be a tick later. */
	private static void watch(ClientLevel level) {
		for (Entity entity : level.entitiesForRendering()) {
			if (!(entity instanceof PayloadCheck.Carrier carrier)) {
				continue;
			}
			if (!spawnSeen) {
				spawnSeen = true;
				Checks.report("spawn", level, carrier.number == PayloadCheck.SPAWN_NUMBER ? null
						: "the spawn data gave " + carrier.number);
			}
			if (!attachmentSeen && carrier.getData(PayloadCheck.ATTACHED) == PayloadCheck.ATTACHED_NUMBER) {
				attachmentSeen = true;
				Checks.report("attachment", level, null);
			}
		}
	}

	/** Takes the menu that opened, asks for the next and in the end says what both held. */
	private static void opened(PayloadCheck.Menu menu) {
		boolean both = PayloadCheck.atPlace() != null;
		boolean first = menu.place == null;
		String problem = menu.number != PayloadCheck.MENU_NUMBER ? "the menu's data gave " + menu.number : null;
		if (!first && !PayloadCheck.MENU_PLACE.equals(menu.place)) {
			problem = "the menu at a place got " + menu.place;
		}
		if (problem != null || !first || !both) {
			Checks.report("menu", Minecraft.getInstance().level, problem);
		}
		// The screen is not shown yet, so the menu is closed on the next turn of the client.
		Minecraft.getInstance().schedule(() -> {
			Minecraft.getInstance().player.closeContainer();
			if (first && both) {
				ClientPacketDistributor.sendToServer(new PayloadCheck.OpenMenu(true));
			}
		});
	}

	/** Lets the game go on: a screen that pauses it would stop the server of a singleplayer world. */
	private static final class MenuScreen extends Screen implements MenuAccess<PayloadCheck.Menu> {
		private final PayloadCheck.Menu menu;

		MenuScreen(PayloadCheck.Menu menu, Inventory inventory, Component title) {
			super(title);
			this.menu = menu;
			opened(menu);
		}

		@Override
		public PayloadCheck.Menu getMenu() {
			return menu;
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}
}
