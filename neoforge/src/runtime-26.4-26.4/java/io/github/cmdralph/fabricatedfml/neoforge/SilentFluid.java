package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Set;
import java.util.function.UnaryOperator;

import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.ExtendedFluidPropertiesAccess;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.ExtendedFluidProperties;
import org.jspecify.annotations.Nullable;

/**
 * A fluid that says nothing to NeoForge, as a Fabric mod's. NeoForge's hooks ask each fluid for what the game asks its
 * tags, so its properties go by those. It has no path type, since the game's own code follows that question.
 */
public final class SilentFluid {
	/** Every fluid. */
	public interface Asked {
		boolean ffml$isSilent();

		/** Whether it is silent, and the game takes it for neither water nor lava and leaves what is in it to Fabric API. */
		boolean ffml$isNeither();
	}

	private static final Set<String> MODS = Set.copyOf(LaunchState.get().packs());

	private final Holder<Fluid> holder;
	private final ExtendedFluidProperties water;
	private final ExtendedFluidProperties lava;
	private final ExtendedFluidProperties neither;

	private SilentFluid(Fluid fluid, Holder<Fluid> holder, ExtendedFluidProperties own) {
		this.holder = holder;
		water = properties(fluid, own, some -> some.canExtinguish(true).supportsBoating(true).canHydrate(true));
		lava = properties(fluid, own, some -> some.canDrown(false).itemMovementMultiplier(0.95).sound(SoundActions.BUCKET_EMPTY, SoundEvents.BUCKET_EMPTY_LAVA));
		neither = properties(fluid, own, some -> some.canDrown(false));
	}

	private static ExtendedFluidProperties properties(Fluid fluid, ExtendedFluidProperties own, UnaryOperator<Fluid.Properties> like) {
		Fluid.Properties properties = like.apply(Fluid.Properties.of()).pathType(null).adjacentPathType(null).descriptionId(own.getDescriptionId());
		return properties.getExtendedProperties().build(fluid);
	}

	/**
	 * @param fluid one that is registered
	 * @return {@code null} for the game's and NeoForge mods' fluids, and for any other that has a property of its own
	 */
	@SuppressWarnings("deprecation")
	public static @Nullable SilentFluid of(Fluid fluid, ExtendedFluidProperties own) {
		String namespace = fluid.builtInRegistryHolder().key().identifier().getNamespace();
		if (namespace.equals(Identifier.DEFAULT_NAMESPACE) || MODS.contains(namespace)) return null;
		return says(own, new ExtendedFluidProperties.Builder().build(fluid)) ? null : new SilentFluid(fluid, fluid.builtInRegistryHolder(), own);
	}

	private static boolean says(ExtendedFluidProperties own, ExtendedFluidProperties nothing) {
		return own.canPushEntity() != nothing.canPushEntity() || own.canDrown() != nothing.canDrown() || own.canExtinguish() != nothing.canExtinguish()
				|| own.supportsBoating() != nothing.supportsBoating() || own.canHydrate() != nothing.canHydrate()
				|| own.getItemMovementMultiplier() != nothing.getItemMovementMultiplier() || own.getLightEmission() != nothing.getLightEmission()
				|| own.getBlockPathType() != nothing.getBlockPathType() || own.getAdjacentBlockPathType() != nothing.getAdjacentBlockPathType()
				|| own.getRarity() != nothing.getRarity() || own.getDripInfo() != nothing.getDripInfo()
				|| !((ExtendedFluidPropertiesAccess) (Object) own).ffml$sounds().isEmpty();
	}

	/** Asked anew each time, as tags come with a world's data and change with it. */
	@SuppressWarnings("deprecation") // the tags the game goes by
	public ExtendedFluidProperties properties() {
		try {
			return holder.is(FluidTags.WATER) ? water : holder.is(FluidTags.LAVA) ? lava : neither;
		} catch (IllegalStateException e) {
			return neither; // no tags yet, before the first world's data
		}
	}

	public boolean isNeither() {
		return properties() == neither;
	}
}
