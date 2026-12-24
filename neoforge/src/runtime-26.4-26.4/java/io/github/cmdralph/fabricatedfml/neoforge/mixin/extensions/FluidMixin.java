package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.neoforge.SilentFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.ExtendedFluidProperties;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What a Fabric mod's fluid answers to NeoForge: what the game's tags say of it. */
@Mixin(Fluid.class)
abstract class FluidMixin implements SilentFluid.Asked {
	private @Nullable SilentFluid ffml$silent;
	private boolean ffml$known;

	@ModifyReturnValue(method = "getExtendedProperties", at = @At("RETURN"))
	private ExtendedFluidProperties ffml$byTags(ExtendedFluidProperties own) {
		SilentFluid silent = ffml$silent(own);
		return silent == null ? own : silent.properties();
	}

	/** Whose fluid it is shows in its name, so nothing is settled before it is registered. */
	@SuppressWarnings("deprecation")
	private @Nullable SilentFluid ffml$silent(ExtendedFluidProperties own) {
		Fluid fluid = (Fluid) (Object) this;
		if (!ffml$known && fluid.builtInRegistryHolder().isBound()) {
			ffml$silent = SilentFluid.of(fluid, own);
			ffml$known = true;
		}
		return ffml$silent;
	}

	@Override
	public boolean ffml$isSilent() {
		return ffml$silent(((Fluid) (Object) this).getExtendedProperties()) != null;
	}

	@Override
	public boolean ffml$isNeither() {
		SilentFluid silent = ffml$silent(((Fluid) (Object) this).getExtendedProperties());
		return silent != null && silent.isNeither();
	}
}
