package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import io.netty.buffer.Unpooled;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppedEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.RegistryManager;
import net.neoforged.neoforge.registries.RegistrySnapshot;
import org.jspecify.annotations.Nullable;

/**
 * On the way out of a server the client gets the numbers of one that lacks two of its entries, as if it had joined that.
 * One is of a registry that no mod adds to, which only NeoForge numbers.
 */
final class NumbersCheck {
	private static final Identifier PROBE = Identifier.fromNamespaceAndPath(FfmlTest.ID, "probe");
	private static final Identifier CUSTOM = Identifier.withDefaultNamespace("custom");

	private static boolean left;
	private static int custom;
	private static @Nullable String problem;

	private NumbersCheck() {
	}

	static void register() {
		NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> {
			// A world of the client's own has its server in the same game, with the same registries.
			if (event.getConnection() != null && !left && !event.getConnection().isMemoryConnection()) {
				leaving();
				ParticleNumbersCheck.leaving();
			}
		});
		NeoForge.EVENT_BUS.addListener(ClientStoppedEvent.class, event -> {
			if (!left) return;
			Checks.report("numbers", "CLIENT", problem == null ? afterwards() : problem);
			ParticleNumbersCheck.left();
		});
	}

	private static void leaving() {
		left = true;
		custom = BuiltInRegistries.STAT_TYPE.getId(CUSTOM);
		RegistryManager.applySnapshot(Map.of(BuiltInRegistries.BLOCK.key().identifier(), without(BuiltInRegistries.BLOCK, Set.of(PROBE)),
				BuiltInRegistries.STAT_TYPE.key().identifier(), without(BuiltInRegistries.STAT_TYPE, Set.of(CUSTOM))), false);
		if (isNumbered()) problem = "a block the server lacks has a number";
		else problem = states("with the server's numbers");
	}

	private static @Nullable String afterwards() {
		int now = BuiltInRegistries.STAT_TYPE.getId(CUSTOM);
		if (now != custom) return "an entry had the number " + custom + ", and " + now + " after leaving a server without it";
		if (!isNumbered()) return "a block has no number after leaving a server without it";
		return states("after leaving");
	}

	/** What has no number is given that of air. */
	private static boolean isNumbered() {
		return BuiltInRegistries.BLOCK.byId(BuiltInRegistries.BLOCK.getId(FfmlTest.PROBE.get())) == FfmlTest.PROBE.get();
	}

	/** The numbers of the states go by those of their blocks. */
	private static @Nullable String states(String when) {
		int number = 0;
		for (Block block : BuiltInRegistries.BLOCK) {
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				if (Block.getId(state) != number || Block.stateById(number) != state) {
					return when + " " + state + " has the number " + Block.getId(state) + " and not " + number;
				}
				number++;
			}
		}
		return null;
	}

	/** What a server sends of a registry in which some entries aren't there, and those after them have moved up. */
	static RegistrySnapshot without(Registry<?> registry, Set<Identifier> missing) {
		List<Identifier> entries = left(registry, missing);
		FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
		buffer.writeVarInt(entries.size());
		for (int i = 0; i < entries.size(); i++) {
			buffer.writeVarInt(i);
			buffer.writeIdentifier(entries.get(i));
		}
		buffer.writeVarInt(0); // other names of entries
		return RegistrySnapshot.STREAM_CODEC.decode(buffer);
	}

	/** The names of the other entries, in the order of their numbers. */
	static List<Identifier> left(Registry<?> registry, Set<Identifier> missing) {
		return registry.keySet().stream().filter(Predicate.not(missing::contains)).sorted(Comparator.comparingInt(registry::getId)).toList();
	}
}
