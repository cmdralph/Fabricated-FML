package io.github.cmdralph.fabricatedfml.neoforge.network;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import io.github.cmdralph.fabricatedfml.neoforge.mixin.network.TagPayloadAccess;
import io.github.cmdralph.fabricatedfml.neoforge.mixin.network.TagsPacketAccess;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagNetworkSerialization;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * What a client that doesn't know NeoForge gets in place of what only NeoForge and its mods' own registries know.
 * Whether it knows NeoForge is what it said when NeoForge asked for its channels ({@link Negotiation}). What Fabric mods
 * add stays.
 */
public final class OtherClients {
	/** The registries that NeoForge and its mods made, which such a client can't have. */
	private static final Set<ResourceKey<?>> OWN_REGISTRIES = ConcurrentHashMap.newKeySet();
	private static final Set<String> OTHERS = others(LaunchState.get());

	private OtherClients() {
	}

	private static Set<String> others(LaunchState state) {
		Set<String> result = new HashSet<>(state.fabricMods().keySet());
		state.standIns().values().forEach(mods -> result.addAll(mods.keySet()));
		result.add(LaunchState.GAME);
		return result;
	}

	public static void ownRegistry(ResourceKey<?> registry) {
		OWN_REGISTRIES.add(registry);
	}

	/** By the name of an entry: only NeoForge itself registers under it. */
	public static boolean isNeoForges(Identifier id) {
		return id.getNamespace().equals("neoforge");
	}

	/**
	 * Whether a client without NeoForge isn't sent an entry of a registry: NeoForge's own, and the argument types of
	 * NeoForge's mods as well, since it is sent none of their arguments. The game and Fabric's mods are in NeoForge's list
	 * of mods too.
	 */
	public static boolean isLeftOut(Identifier registry, Identifier id) {
		if (!registry.equals(Registries.COMMAND_ARGUMENT_TYPE.identifier())) return isNeoForges(id);
		return ModList.get().isLoaded(id.getNamespace()) && !OTHERS.contains(id.getNamespace());
	}

	/**
	 * Fabric's map of the registries without the entries that are left out, and without a registry where only the game's
	 * are left then. A client gives the entries it is sent their numbers and counts its own on from the highest, so entries
	 * can only be left out at the end, where {@link RegistryOrder} has put them: a registry that would be left with a gap
	 * stays whole, and Fabric API refuses the client for it.
	 */
	public static Map<Identifier, Object2IntMap<Identifier>> registries(Map<Identifier, Object2IntMap<Identifier>> all) {
		Map<Identifier, Object2IntMap<Identifier>> result = new LinkedHashMap<>();
		all.forEach((registry, entries) -> {
			Object2IntMap<Identifier> others = new Object2IntLinkedOpenHashMap<>();
			boolean modded = false;
			boolean gap = false;
			for (Object2IntMap.Entry<Identifier> entry : entries.object2IntEntrySet()) {
				Identifier id = entry.getKey();
				if (isLeftOut(registry, id)) continue;
				others.put(id, entry.getIntValue());
				modded |= !id.getNamespace().equals("minecraft") && !id.getNamespace().equals("brigadier");
			}
			for (int number : others.values()) gap |= number >= others.size();
			if (others.size() == entries.size() || gap) result.put(registry, entries);
			else if (modded) result.put(registry, others);
		});
		return result;
	}

	/** The tags without those of registries the client lacks, and without the numbers of NeoForge's entries. */
	public static ClientboundUpdateTagsPacket tags(ClientboundUpdateTagsPacket packet) {
		Map<ResourceKey<? extends Registry<?>>, TagNetworkSerialization.NetworkPayload> result = new HashMap<>();
		((TagsPacketAccess) (Object) packet).ffml$tags().forEach((key, payload) -> {
			if (OWN_REGISTRIES.contains(key) || isNeoForges(key.identifier())) return;
			// Data packs' registries have no entries of NeoForge's by number.
			Registry<?> registry = BuiltInRegistries.REGISTRY.getValue(key.identifier());
			result.put(key, registry == null ? payload : withoutEntries(registry, payload));
		});
		return new ClientboundUpdateTagsPacket(result);
	}

	private static <T> TagNetworkSerialization.NetworkPayload withoutEntries(Registry<T> registry,
			TagNetworkSerialization.NetworkPayload payload) {
		Map<Identifier, IntList> result = new HashMap<>();
		((TagPayloadAccess) (Object) payload).ffml$tags().forEach((tag, numbers) -> {
			IntList others = new IntArrayList(numbers.size());
			for (int i = 0; i < numbers.size(); i++) {
				int number = numbers.getInt(i);
				Identifier id = registry.getKey(registry.byId(number));
				if (id == null || !isNeoForges(id)) others.add(number);
			}
			result.put(tag, others);
		});
		return TagPayloadAccess.ffml$create(result);
	}

	/** An entity's attributes without NeoForge's, which the client couldn't read. */
	public static ClientboundUpdateAttributesPacket attributes(ClientboundUpdateAttributesPacket packet) {
		ClientboundUpdateAttributesPacket result = new ClientboundUpdateAttributesPacket(packet.getEntityId(), List.of());
		packet.getValues().stream()
				.filter(value -> !value.attribute().is(key -> isNeoForges(key.identifier())))
				.forEach(result.getValues()::add);
		return result;
	}

	/**
	 * The codec of an item's attribute modifiers, in place of the game's and of NeoForge's, which takes those of Fabric
	 * mods out too.
	 */
	public static StreamCodec<RegistryFriendlyByteBuf, ItemAttributeModifiers> attributeModifiers() {
		StreamCodec<RegistryFriendlyByteBuf, List<ItemAttributeModifiers.Entry>> entries =
				ItemAttributeModifiers.Entry.STREAM_CODEC.apply(ByteBufCodecs.list());
		return StreamCodec.of((buffer, value) -> entries.encode(buffer, buffer.getConnectionType() == ConnectionType.OTHER
				? value.modifiers().stream().filter(entry -> !entry.attribute().is(key -> isNeoForges(key.identifier()))).toList()
				: value.modifiers()), buffer -> new ItemAttributeModifiers(entries.decode(buffer)));
	}

	/** An empty slot in place of one that NeoForge draws in a way of its own, at any depth of a recipe's display. */
	public static StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> slotDisplays(
			StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> codec) {
		return StreamCodec.of((buffer, display) -> codec.encode(buffer, buffer.getConnectionType() == ConnectionType.OTHER
				&& isNeoForges(BuiltInRegistries.SLOT_DISPLAY.getKey(display.type())) ? SlotDisplay.Empty.INSTANCE : display),
				codec::decode);
	}
}
