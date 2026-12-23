package io.github.cmdralph.fabricatedfml.testmod;

import io.netty.buffer.ByteBuf;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jspecify.annotations.Nullable;

/**
 * What goes over the network for a NeoForge mod: a payload there and back in a configuration task, and once the client
 * is in a world, which {@link PayloadCheckClient} drives: a ping with a reply, a bundle, a payload too large for one
 * packet, menus with data for the client, and an entity with spawn data and a synced attachment.
 */
public final class PayloadCheck {
	/** More than one packet holds, on any connection. */
	static final int LARGE = 10_000_000;
	static final int MENU_NUMBER = 4711;
	static final BlockPos MENU_PLACE = new BlockPos(1, 2, 3);
	static final int SPAWN_NUMBER = 815;
	static final int ATTACHED_NUMBER = 42;

	private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, FfmlTest.ID);
	private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, FfmlTest.ID);
	private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(
			NeoForgeRegistries.Keys.ATTACHMENT_TYPES, FfmlTest.ID);

	static final DeferredHolder<MenuType<?>, MenuType<Menu>> MENU = MENUS.register("menu",
			() -> IMenuTypeExtension.create((id, inventory, data) -> new Menu(id, data.readInt(),
					data.isReadable() ? data.readBlockPos() : null)));
	static final DeferredHolder<EntityType<?>, EntityType<Carrier>> CARRIER = ENTITIES.register("carrier",
			id -> EntityType.Builder.<Carrier>of(Carrier::new, MobCategory.MISC).noSave().noSummon()
					.build(ResourceKey.create(Registries.ENTITY_TYPE, id)));
	static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> ATTACHED = ATTACHMENTS.register("attached",
			() -> AttachmentType.builder(() -> 0).sync(ByteBufCodecs.VAR_INT).build());

	private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type("ffmltest:greeting");

	private static volatile boolean answered;

	/** In the configuration phase: the server asks with 1, the client answers with 2. */
	public record Greeting(int number) implements CustomPacketPayload {
		public static final Type<Greeting> TYPE = typeNamed("greeting");
		static final StreamCodec<ByteBuf, Greeting> CODEC = ByteBufCodecs.VAR_INT.map(Greeting::new, Greeting::number);

		@Override
		public Type<Greeting> type() {
			return TYPE;
		}
	}

	/** The client sends 1, the server replies with 2. */
	public record Ping(int number) implements CustomPacketPayload {
		public static final Type<Ping> TYPE = typeNamed("ping");
		static final StreamCodec<ByteBuf, Ping> CODEC = ByteBufCodecs.VAR_INT.map(Ping::new, Ping::number);

		@Override
		public Type<Ping> type() {
			return TYPE;
		}
	}

	/** One of two that the server sends together. */
	public record Part(int number) implements CustomPacketPayload {
		public static final Type<Part> TYPE = typeNamed("part");
		static final StreamCodec<ByteBuf, Part> CODEC = ByteBufCodecs.VAR_INT.map(Part::new, Part::number);

		@Override
		public Type<Part> type() {
			return TYPE;
		}
	}

	/** Sent to the client, which sends it back. */
	public record Large(byte[] data) implements CustomPacketPayload {
		public static final Type<Large> TYPE = typeNamed("large");
		static final StreamCodec<ByteBuf, Large> CODEC = ByteBufCodecs.byteArray(LARGE).map(Large::new, Large::data);

		@Override
		public Type<Large> type() {
			return TYPE;
		}
	}

	/** Asks the server to open the menu, with or without a block's place. */
	public record OpenMenu(boolean atPlace) implements CustomPacketPayload {
		public static final Type<OpenMenu> TYPE = typeNamed("open_menu");
		static final StreamCodec<ByteBuf, OpenMenu> CODEC = ByteBufCodecs.BOOL.map(OpenMenu::new, OpenMenu::atPlace);

		@Override
		public Type<OpenMenu> type() {
			return TYPE;
		}
	}

	private PayloadCheck() {
	}

	static void register(IEventBus modBus) {
		MENUS.register(modBus);
		ENTITIES.register(modBus);
		ATTACHMENTS.register(modBus);
		modBus.addListener(RegisterPayloadHandlersEvent.class, PayloadCheck::payloads);
		modBus.addListener(RegisterConfigurationTasksEvent.class, event -> event.register(new Greet()));
	}

	/** The handlers for what the client gets are {@link PayloadCheckClient}'s. */
	private static void payloads(RegisterPayloadHandlersEvent event) {
		PayloadRegistrar registrar = event.registrar("1");
		registrar.configurationBidirectional(Greeting.TYPE, Greeting.CODEC, PayloadCheck::greeted);
		registrar.playToClient(Part.TYPE, Part.CODEC);
		registrar.playBidirectional(Large.TYPE, Large.CODEC, PayloadCheck::large);
		registrar.playToServer(OpenMenu.TYPE, OpenMenu.CODEC, PayloadCheck::openMenu);
		registrar.executesOn(HandlerThread.NETWORK).playBidirectional(Ping.TYPE, Ping.CODEC, PayloadCheck::ping);
	}

	private static void greeted(Greeting greeting, IPayloadContext context) {
		answered = greeting.number() == 2;
		context.finishCurrentTask(TASK);
	}

	/** Comes on the network's thread, and goes on in the server's. */
	private static void ping(Ping ping, IPayloadContext context) {
		context.enqueueWork(() -> {
			ServerPlayer player = (ServerPlayer) context.player();
			ServerLevel level = player.level();
			String problem = ping.number() != 1 ? "the ping carries " + ping.number()
					: level.getServer().isSameThread() ? null : "the work was not run on the server's thread";
			Checks.report("payload", level, problem);
			Checks.report("config", level, answered ? null : "the client's answer to the configuration task did not arrive");
			Checks.report("channel", level, player.connection.hasChannel(Ping.TYPE) && !player.connection.hasChannel(unheard())
					? null : "the server says the client has other channels than it has");
			context.reply(new Ping(2));
			PacketDistributor.sendToPlayer(player, new Part(1), new Part(2));
			PacketDistributor.sendToPlayer(player, new Large(pattern()));
			spawn(player);
		});
	}

	private static void large(Large large, IPayloadContext context) {
		Checks.report("large", context.player().level(), Arrays.equals(large.data(), pattern()) ? null
				: "what came back has " + large.data().length + " bytes that differ from those sent");
	}

	private static void openMenu(OpenMenu open, IPayloadContext context) {
		Player player = context.player();
		Method atPlace = atPlace();
		if (!open.atPlace()) {
			player.openMenu(new Provider());
		} else if (atPlace != null) {
			try {
				atPlace.invoke(player, new Provider(), MENU_PLACE);
			} catch (IllegalAccessException | InvocationTargetException e) {
				throw new IllegalStateException("openMenu can't be called", e);
			}
		}
	}

	/** {@code openMenu(provider, pos)}, which NeoForge has up to Minecraft 26.3. */
	static @Nullable Method atPlace() {
		try {
			return Player.class.getMethod("openMenu", MenuProvider.class, BlockPos.class);
		} catch (NoSuchMethodException e) {
			return null;
		}
	}

	private static void spawn(ServerPlayer player) {
		Carrier entity = new Carrier(CARRIER.get(), player.level());
		entity.number = SPAWN_NUMBER;
		entity.setData(ATTACHED, ATTACHED_NUMBER);
		entity.setPos(player.getX(), player.getY(), player.getZ());
		player.level().addFreshEntity(entity);
	}

	static byte[] pattern() {
		byte[] data = new byte[LARGE];
		for (int i = 0; i < data.length; i++) {
			data[i] = (byte) (i % 251);
		}
		return data;
	}

	/** A payload nothing registers. */
	static Identifier unheard() {
		return Identifier.fromNamespaceAndPath(FfmlTest.ID, "unheard");
	}

	private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> typeNamed(String name) {
		return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(FfmlTest.ID, name));
	}

	private record Greet() implements ICustomConfigurationTask {
		@Override
		public void run(Consumer<CustomPacketPayload> sender) {
			sender.accept(new Greeting(1));
		}

		@Override
		public ConfigurationTask.Type type() {
			return TASK;
		}
	}

	/** Sends the client a number with the menu. */
	private static final class Provider implements MenuProvider {
		@Override
		public Component getDisplayName() {
			return Component.literal("ffmltest");
		}

		@Override
		public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
			return new Menu(id, MENU_NUMBER, null);
		}

		@Override
		public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
			buffer.writeInt(MENU_NUMBER);
		}
	}

	/** A menu without slots, which keeps what its data said. */
	public static final class Menu extends AbstractContainerMenu {
		final int number;
		final @Nullable BlockPos place;

		Menu(int id, int number, @Nullable BlockPos place) {
			super(MENU.get(), id);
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

	/** An entity that only carries data to the client. */
	public static final class Carrier extends Entity implements IEntityWithComplexSpawn {
		int number;

		Carrier(EntityType<?> type, Level level) {
			super(type, level);
		}

		@Override
		public void writeSpawnData(RegistryFriendlyByteBuf buffer) {
			buffer.writeInt(number);
		}

		@Override
		public void readSpawnData(RegistryFriendlyByteBuf buffer) {
			number = buffer.readInt();
		}

		@Override
		protected void defineSynchedData(SynchedEntityData.Builder builder) {
		}

		@Override
		public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
			return false;
		}

		@Override
		protected void readAdditionalSaveData(ValueInput input) {
		}

		@Override
		protected void addAdditionalSaveData(ValueOutput output) {
		}
	}
}
