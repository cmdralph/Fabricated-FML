package io.github.cmdralph.fabricatedfml.forge.network;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.tree.RootCommandNode;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import io.github.cmdralph.fabricatedfml.forge.mixin.network.TagPayloadAccess;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.TestClassNameArgument;
import net.minecraft.gametest.framework.TestFunctionArgument;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateTagsPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagNetworkSerialization;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.RegistryManager;

/**
 * What a client that doesn't know Forge gets in place of what only Forge and its mods know. Whether it knows Forge is
 * what it said when it connected ({@code NetworkHooks.isVanillaConnection}). What Fabric mods add stays.
 */
public final class OtherClients {
	private static final Set<String> OTHERS = others(LaunchState.get());

	private OtherClients() {
	}

	private static Set<String> others(LaunchState state) {
		Set<String> result = new HashSet<>(state.fabricMods().keySet());
		state.standIns().values().forEach(mods -> result.addAll(mods.keySet()));
		result.add(LaunchState.GAME);
		return result;
	}

	/** By the name of an entry: only Forge itself registers under it. */
	public static boolean isForges(ResourceLocation id) {
		return id.getNamespace().equals("forge");
	}

	/** By the namespace: Forge and the mods it has loaded. The game and Fabric's mods are in Forge's list of mods too. */
	static boolean isForgesOrItsMods(ResourceLocation id) {
		return ModList.get().isLoaded(id.getNamespace()) && !OTHERS.contains(id.getNamespace());
	}

	/**
	 * Whether a client without Forge isn't sent an entry of a registry: Forge's own, and the argument types of Forge's mods
	 * as well, since it is sent none of their arguments.
	 */
	static boolean isLeftOut(ResourceLocation registry, ResourceLocation id) {
		return registry.equals(Registries.COMMAND_ARGUMENT_TYPE.location()) ? isForgesOrItsMods(id) : isForges(id);
	}

	/**
	 * Fabric's map of the registries without the entries that are left out, and without a registry where only the game's
	 * are left then, or one that is synced only for Forge's mods. A client gives the entries it is sent their numbers and
	 * counts its own on from the highest, so entries can only be left out at the end, where {@link RegistryOrder} has put
	 * them: a registry that would be left with a gap stays whole, and Fabric API refuses the client for it.
	 */
	public static Map<ResourceLocation, Object2IntMap<ResourceLocation>> registries(
			Map<ResourceLocation, Object2IntMap<ResourceLocation>> all) {
		Map<ResourceLocation, Object2IntMap<ResourceLocation>> result = new LinkedHashMap<>();
		all.forEach((registry, entries) -> {
			if (RegistryOrder.syncsPotionsForForge() && registry.equals(Registries.POTION.location())) return;
			Object2IntMap<ResourceLocation> others = new Object2IntLinkedOpenHashMap<>();
			boolean modded = false;
			boolean gap = false;
			for (Object2IntMap.Entry<ResourceLocation> entry : entries.object2IntEntrySet()) {
				ResourceLocation id = entry.getKey();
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

	/** The tags without those of registries the client lacks, and without the numbers of Forge's entries. */
	public static ClientboundUpdateTagsPacket tags(ClientboundUpdateTagsPacket packet) {
		Map<ResourceKey<? extends Registry<?>>, TagNetworkSerialization.NetworkPayload> result = new HashMap<>();
		packet.getTags().forEach((key, payload) -> {
			// Forge's registries that are not the game's own, and by the name also the ones for data packs.
			boolean forges = isForgesOrItsMods(key.location()) || RegistryManager.ACTIVE.getRegistry(key.location()) != null
					&& !RegistryManager.getVanillaRegistryKeys().contains(key.location());
			if (forges) return;
			Registry<?> registry = BuiltInRegistries.REGISTRY.get(key.location());
			result.put(key, registry == null ? payload : withoutForges(registry, payload));
		});
		return new ClientboundUpdateTagsPacket(result);
	}

	private static <T> TagNetworkSerialization.NetworkPayload withoutForges(Registry<T> registry,
			TagNetworkSerialization.NetworkPayload payload) {
		Map<ResourceLocation, IntList> result = new HashMap<>();
		((TagPayloadAccess) (Object) payload).ffml$tags().forEach((tag, numbers) -> {
			IntList others = new IntArrayList(numbers.size());
			for (int i = 0; i < numbers.size(); i++) {
				int number = numbers.getInt(i);
				T entry = registry.byId(number);
				ResourceLocation id = entry == null ? null : registry.getKey(entry);
				if (id == null || !isForges(id)) others.add(number);
			}
			result.put(tag, others);
		});
		return TagPayloadAccess.ffml$create(result);
	}

	/** An entity's attributes without those of Forge and its mods, which the client doesn't have. */
	public static ClientboundUpdateAttributesPacket attributes(ClientboundUpdateAttributesPacket packet) {
		ClientboundUpdateAttributesPacket result = new ClientboundUpdateAttributesPacket(packet.getEntityId(), List.of());
		for (ClientboundUpdateAttributesPacket.AttributeSnapshot value : packet.getValues()) {
			ResourceLocation id = BuiltInRegistries.ATTRIBUTE.getKey(value.getAttribute());
			if (id != null && !isForgesOrItsMods(id)) result.getValues().add(value);
		}
		return result;
	}

	/**
	 * The commands without the arguments of types that the client doesn't have and couldn't read: those of Forge and its
	 * mods, and the game tests', which the game has only where they are switched on.
	 */
	public static RootCommandNode<SharedSuggestionProvider> commands(RootCommandNode<SharedSuggestionProvider> root) {
		return CommandTrees.withArguments(root, OtherClients::knows);
	}

	private static boolean knows(ArgumentType<?> argument) {
		if (argument instanceof TestFunctionArgument || argument instanceof TestClassNameArgument) return false;
		ResourceLocation id = BuiltInRegistries.COMMAND_ARGUMENT_TYPE.getKey(ArgumentTypeInfos.byClass(argument));
		return id != null && !isForgesOrItsMods(id);
	}
}
