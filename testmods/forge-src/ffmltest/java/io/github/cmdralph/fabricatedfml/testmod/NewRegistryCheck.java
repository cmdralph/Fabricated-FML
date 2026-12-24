package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.Codec;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DataPackRegistryEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.NewRegistryEvent;
import net.minecraftforge.registries.RegistryBuilder;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/** A registry of the mod's own with an entry from its code, and one of the world's with an entry from its data. */
final class NewRegistryCheck {
	private static final DeferredRegister<Gadget> GADGETS = DeferredRegister.create(FfmlTest.id("gadgets"), FfmlTest.ID);
	private static final RegistryObject<Gadget> SPANNER = GADGETS.register("spanner", Gadget::new);
	private static final ResourceKey<Registry<Fruit>> FRUITS = ResourceKey.createRegistryKey(FfmlTest.id("fruits"));

	private static Supplier<IForgeRegistry<Gadget>> gadgets;

	private static final class Gadget {
	}

	private record Fruit(int seeds) {
		static final Codec<Fruit> CODEC = Codec.INT.fieldOf("seeds").xmap(Fruit::new, Fruit::seeds).codec();
	}

	private NewRegistryCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, NewRegistryEvent.class,
				event -> gadgets = event.create(new RegistryBuilder<Gadget>().setName(FfmlTest.id("gadgets")).hasTags()));
		modBus.addListener(EventPriority.NORMAL, false, DataPackRegistryEvent.NewRegistry.class,
				event -> event.dataPackRegistry(FRUITS, Fruit.CODEC));
		GADGETS.register(modBus);
	}

	static void check(ServerLevel level) {
		Checks.run("newregistry", level, () -> problem(level));
	}

	private static @Nullable String problem(ServerLevel level) {
		if (gadgets == null) return "NewRegistryEvent never came";
		Gadget found = gadgets.get().getValue(FfmlTest.id("spanner"));
		if (found != SPANNER.get()) return "the mod's registry holds " + found + " as ffmltest:spanner";
		// Forge reads the tags of a mod's registry from a folder that begins with the registry's namespace.
		var tags = gadgets.get().tags();
		if (!tags.getTag(tags.createTagKey(FfmlTest.id("tools"))).contains(found)) {
			return "#ffmltest:tools of the mod's registry doesn't hold ffmltest:spanner";
		}
		Fruit quince = level.registryAccess().registryOrThrow(FRUITS).get(FfmlTest.id("quince"));
		return quince != null && quince.seeds() == 5 ? null : "the mod's data registry holds " + quince + " as ffmltest:quince";
	}
}
