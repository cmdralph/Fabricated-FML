package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.mojang.serialization.Codec;
import net.minecraft.resources.RegistryDataLoader;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraftforge.registries.DataPackRegistryEvent$DataPackRegistryData", remap = false)
public interface DataPackRegistryDataAccess {
	@Accessor("loaderData")
	RegistryDataLoader.RegistryData<?> ffml$loaderData();

	@Accessor("networkCodec")
	@Nullable Codec<?> ffml$networkCodec();
}
