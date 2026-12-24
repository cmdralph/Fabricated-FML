package io.github.cmdralph.fabricatedfml.testmod;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegistryManager;
import org.jetbrains.annotations.Nullable;

/**
 * On the way out of a server the client gets the numbers of one that lacks the first entry of this mod's in each registry,
 * as if it had joined that: Forge's registries and the game's have to agree on them, and to have their own again afterwards.
 *
 * <p>Fabric API gives the numbers. It is named by reflection only, as the test mods are built without it.
 */
public final class NumbersCheck {
	private static final String SYNC = "net.fabricmc.fabric.impl.registry.sync.";

	private static Map<ResourceLocation, Map<ResourceLocation, Integer>> before = Map.of();
	private static @Nullable String problem;

	private NumbersCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientPlayerNetworkEvent.LoggingOut.class, event -> {
			// A world of the client's own has its server in the same game, with the same registries.
			if (event.getConnection() == null || !before.isEmpty() || event.getConnection().isMemoryConnection()) return;
			try {
				leaving();
			} catch (ReflectiveOperationException e) {
				problem = "it ended with " + e;
			}
		});
	}

	/** The client ends, in no world and on no server any more. */
	public static void left() {
		if (before.isEmpty()) return;
		if (problem == null && !numbers(before).equals(before)) problem = "a registry has other numbers after leaving a server";
		Checks.report("numbers", "CLIENT", problem == null ? agree("after leaving") : problem);
	}

	private static void leaving() throws ReflectiveOperationException {
		Class<?> manager = Class.forName(SYNC + "RegistrySyncManager");
		@SuppressWarnings("unchecked")
		var synced = (Map<ResourceLocation, Object2IntMap<ResourceLocation>>) manager.getMethod("createAndPopulateRegistryMap", boolean.class, Map.class)
				.invoke(null, true, null);
		before = numbers(synced);
		Map<ResourceLocation, Object2IntMap<ResourceLocation>> servers = new TreeMap<>();
		before.forEach((registry, own) -> servers.put(registry, without(own)));

		Class<?> mode = Class.forName(SYNC + "RemappableRegistry$RemapMode");
		manager.getMethod("apply", Map.class, mode).invoke(null, servers, mode.getField("REMOTE").get(null));

		if (!moved(servers)) {
			problem = "no entry got another number";
			return;
		}
		for (var registry : servers.entrySet()) {
			for (var entry : registry.getValue().object2IntEntrySet()) {
				int now = number(registry.getKey(), entry.getKey());
				if (now != entry.getIntValue()) {
					problem = entry.getKey() + " of " + registry.getKey() + " has the number " + now + " and " + entry.getIntValue() + " on the server";
					return;
				}
			}
		}
		problem = agree("with the server's numbers");
	}

	private static boolean moved(Map<ResourceLocation, Object2IntMap<ResourceLocation>> servers) {
		return servers.entrySet().stream().anyMatch(registry -> registry.getValue().object2IntEntrySet().stream()
				.anyMatch(entry -> before.get(registry.getKey()).get(entry.getKey()) != entry.getIntValue()));
	}

	/** What a server sends that lacks one entry: those after it have moved up. */
	private static Object2IntMap<ResourceLocation> without(Map<ResourceLocation, Integer> own) {
		List<ResourceLocation> entries = own.keySet().stream().sorted(Comparator.comparingInt(own::get)).toList();
		ResourceLocation missing = entries.stream().filter(entry -> entry.getNamespace().equals(FfmlTest.ID)).findFirst().orElse(null);
		Object2IntMap<ResourceLocation> numbers = new Object2IntOpenHashMap<>();
		for (ResourceLocation entry : entries) {
			if (!entry.equals(missing)) numbers.put(entry, numbers.size());
		}
		return numbers;
	}

	/** The numbers that the game has now in these registries. */
	private static Map<ResourceLocation, Map<ResourceLocation, Integer>> numbers(Map<ResourceLocation, ?> registries) {
		Map<ResourceLocation, Map<ResourceLocation, Integer>> numbers = new TreeMap<>();
		for (ResourceLocation name : registries.keySet()) {
			Map<ResourceLocation, Integer> entries = new TreeMap<>();
			BuiltInRegistries.REGISTRY.get(name).keySet().forEach(entry -> entries.put(entry, number(name, entry)));
			numbers.put(name, entries);
		}
		return numbers;
	}

	private static int number(ResourceLocation registry, ResourceLocation entry) {
		return number(BuiltInRegistries.REGISTRY.get(registry), entry);
	}

	private static <T> int number(Registry<T> registry, ResourceLocation entry) {
		return registry.getId(registry.get(entry));
	}

	/** Forge's view of each registry and the states of the blocks go by the numbers of the game's. */
	@SuppressWarnings("deprecation") // The game's registry goes by its numbers, which Forge's may not.
	private static @Nullable String agree(String when) {
		for (ResourceLocation name : before.keySet()) {
			ForgeRegistry<?> forges = RegistryManager.ACTIVE.getRegistry(name);
			if (forges == null) continue;
			for (ResourceLocation entry : before.get(name).keySet()) {
				if (forges.getID(entry) != number(name, entry)) {
					return when + " " + entry + " of " + name + " has the number " + number(name, entry) + " and " + forges.getID(entry) + " to Forge";
				}
			}
		}
		// The game lists its blocks in the order they had when it was first asked for that.
		List<Block> blocks = BuiltInRegistries.BLOCK.stream().sorted(Comparator.comparingInt(BuiltInRegistries.BLOCK::getId)).toList();
		int number = 0;
		for (Block block : blocks) {
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				if (Block.getId(state) != number || Block.stateById(number) != state) {
					return when + " " + state + " has the number " + Block.getId(state) + " and not " + number;
				}
				number++;
			}
		}
		return null;
	}
}
