package io.github.cmdralph.fabricatedfml.harness.net;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.fabricmc.fabric.api.networking.v1.FabricServerConfigurationPacketListenerImpl;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a client has to get from a server it joins: a tag of a Fabric mod's synced dynamic registry, and a payload
 * larger than the game takes in one packet, there and back while the connection is configured. ci/checks.tsv reads its
 * lines.
 */
public final class NetHarness implements ModInitializer {
	private static final String MOD_ID = "ffml-harness-net";
	static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	static final ResourceKey<Registry<Thing>> THINGS = ResourceKey.createRegistryKey(id("thing"));
	static final ResourceKey<Thing> FIRST = ResourceKey.create(THINGS, id("first"));
	static final TagKey<Thing> MARKED = TagKey.create(THINGS, id("marked"));

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	record Thing(String name) {
		static final Codec<Thing> CODEC = RecordCodecBuilder.create(instance -> instance
				.group(Codec.STRING.fieldOf("name").forGetter(Thing::name))
				.apply(instance, Thing::new));
	}

	record Large(byte[] data) implements CustomPacketPayload {
		private static final int SIZE = 3 * 1024 * 1024;
		static final CustomPacketPayload.Type<Large> TYPE = new CustomPacketPayload.Type<>(id("large"));
		static final StreamCodec<FriendlyByteBuf, Large> CODEC = CustomPacketPayload.codec(
				(payload, buffer) -> buffer.writeByteArray(payload.data), buffer -> new Large(buffer.readByteArray()));

		/** Bytes that differ from one part of the payload to the next, so parts put together wrongly don't match. */
		static Large expected() {
			byte[] data = new byte[SIZE];
			for (int i = 0; i < SIZE; i++) {
				data[i] = (byte) (i * 31 + (i >>> 8) + (i >>> 16));
			}
			return new Large(data);
		}

		@Override
		public CustomPacketPayload.Type<Large> type() {
			return TYPE;
		}

		/** Logs whether the bytes are those that were sent, on the side that got them. */
		void report(String side) {
			byte[] sent = expected().data;
			if (Arrays.equals(sent, data)) {
				LOGGER.info("HARNESS large arrived ({})", side);
			} else {
				LOGGER.error("HARNESS large is wrong ({}): {} bytes, the first wrong one at {}", side, data.length,
						Arrays.mismatch(sent, data));
			}
		}
	}

	private record SendLarge() implements ConfigurationTask {
		static final ConfigurationTask.Type TYPE = new ConfigurationTask.Type(MOD_ID + ":large");

		@Override
		public void start(Consumer<Packet<?>> sender) {
			sender.accept(ServerConfigurationNetworking.createClientboundPacket(Large.expected()));
		}

		@Override
		public ConfigurationTask.Type type() {
			return TYPE;
		}
	}

	/** A Fabric mod says as it starts which attributes its mobs have, and gets those of the platform with the game's. */
	private static void mob() {
		AttributeSupplier mob = Mob.createMobAttributes().build();
		String added = BuiltInRegistries.ATTRIBUTE.listElements().filter(mob::hasAttribute)
				.map(one -> one.key().identifier()).filter(name -> !name.getNamespace().equals("minecraft"))
				.map(Identifier::toString).sorted().collect(Collectors.joining(" "));
		LOGGER.info("HARNESS a mob has more than the game's attributes: {}", added);
	}

	@Override
	public void onInitialize() {
		mob();
		ServerChecks.register();
		DynamicRegistries.registerSynced(THINGS, Thing.CODEC);
		PayloadTypeRegistry.clientboundConfiguration().registerLarge(Large.TYPE, Large.CODEC, Large.SIZE + 16);
		PayloadTypeRegistry.serverboundConfiguration().registerLarge(Large.TYPE, Large.CODEC, Large.SIZE + 16);
		ServerConfigurationConnectionEvents.CONFIGURE.register((listener, server) -> {
			if (ServerConfigurationNetworking.canSend(listener, Large.TYPE)) {
				// Fabric API adds the tasks to the listener; the cast says so without Loom's interface injection.
				((FabricServerConfigurationPacketListenerImpl) listener).addTask(new SendLarge());
			}
		});
		ServerConfigurationNetworking.registerGlobalReceiver(Large.TYPE, (payload, context) -> {
			payload.report("server");
			((FabricServerConfigurationPacketListenerImpl) context.packetListener()).completeTask(SendLarge.TYPE);
		});
	}
}
