package io.github.cmdralph.fabricatedfml.harness.net;

import java.util.Arrays;
import java.util.stream.Collectors;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a client has to get from a server it joins: a tag of a Fabric mod's synced dynamic registry, and a question
 * nearly as large as the game takes while the client logs in, there and back. ci/checks.tsv reads its lines.
 */
public final class NetHarness implements ModInitializer {
	private static final String MOD_ID = "ffml-harness-net";
	static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	static final ResourceKey<Registry<Thing>> THINGS = ResourceKey.createRegistryKey(id("thing"));
	static final ResourceKey<Thing> FIRST = ResourceKey.create(THINGS, id("first"));
	static final TagKey<Thing> MARKED = TagKey.create(THINGS, id("marked"));
	static final ResourceLocation LARGE = id("large");
	private static final int SIZE = 1_000_000;

	private static ResourceLocation id(String path) {
		return new ResourceLocation(MOD_ID, path);
	}

	record Thing(String name) {
		static final Codec<Thing> CODEC = RecordCodecBuilder.create(instance -> instance
				.group(Codec.STRING.fieldOf("name").forGetter(Thing::name))
				.apply(instance, Thing::new));
	}

	/** Bytes that differ from one part of the packet to the next, so parts put together wrongly don't match. */
	private static byte[] expected() {
		byte[] data = new byte[SIZE];
		for (int i = 0; i < SIZE; i++) {
			data[i] = (byte) (i * 31 + (i >>> 8) + (i >>> 16));
		}
		return data;
	}

	static FriendlyByteBuf large() {
		FriendlyByteBuf buffer = PacketByteBufs.create();
		buffer.writeByteArray(expected());
		return buffer;
	}

	/** Logs whether the bytes are those that were sent, on the side that got them. */
	static void report(String side, FriendlyByteBuf buffer) {
		byte[] data = buffer.readByteArray();
		byte[] sent = expected();
		if (Arrays.equals(sent, data)) {
			LOGGER.info("HARNESS large arrived ({})", side);
		} else {
			LOGGER.error("HARNESS large is wrong ({}): {} bytes, the first wrong one at {}", side, data.length,
					Arrays.mismatch(sent, data));
		}
	}

	/** A Fabric mod says as it starts which attributes its mobs have, and gets those of the platform with the game's. */
	private static void mob() {
		AttributeSupplier mob = Mob.createMobAttributes().build();
		String added = BuiltInRegistries.ATTRIBUTE.entrySet().stream().filter(one -> mob.hasAttribute(one.getValue()))
				.map(one -> one.getKey().location()).filter(name -> !name.getNamespace().equals("minecraft"))
				.map(ResourceLocation::toString).sorted().collect(Collectors.joining(" "));
		LOGGER.info("HARNESS a mob has more than the game's attributes: {}", added);
	}

	@Override
	public void onInitialize() {
		mob();
		ServerChecks.register();
		DynamicRegistries.registerSynced(THINGS, Thing.CODEC);
		ServerLoginConnectionEvents.QUERY_START.register((listener, server, sender, synchronizer) -> sender.sendPacket(LARGE, large()));
		ServerLoginNetworking.registerGlobalReceiver(LARGE, (server, listener, understood, buffer, synchronizer, sender) -> {
			// A client without the harness says that it doesn't know the question.
			if (understood) report("server", buffer);
		});
	}
}
