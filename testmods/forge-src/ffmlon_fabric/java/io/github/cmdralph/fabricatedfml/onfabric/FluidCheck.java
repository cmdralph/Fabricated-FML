package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.EmptyFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.FluidType;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Two fluids that say no {@code FluidType}, as those of a Fabric mod: one in the game's tag of water and one in no tag.
 * Forge itself throws for them, so this mod, which it can't load, is where they can be.
 */
final class FluidCheck {
	private static final ResourceLocation BRINE = ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "brine");
	private static final ResourceLocation SLUDGE = ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "sludge");

	private FluidCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> {
			event.register(Registries.FLUID, BRINE, () -> new EmptyFluid() {
			});
			event.register(Registries.FLUID, SLUDGE, () -> new EmptyFluid() {
			});
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> started());
	}

	private static void started() {
		String problem = wrong(BRINE, ForgeMod.WATER_TYPE.get());
		if (problem == null) {
			problem = wrong(SLUDGE, ForgeMod.EMPTY_TYPE.get());
		}
		OnFabric.report("fluid", problem);
	}

	private static @Nullable String wrong(ResourceLocation id, FluidType expected) {
		Fluid fluid = ForgeRegistries.FLUIDS.getValue(id);
		FluidType type = fluid.getFluidType();
		return type == expected ? null : id + " has the type " + type + " instead of " + expected;
	}
}
