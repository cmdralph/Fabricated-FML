package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.List;
import java.util.function.Supplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.neoforge.common.util.Lazy;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge changes biomes after the generator was made, so what it remembers of their features has to be forgotten. */
@Mixin(ChunkGenerator.class)
abstract class ChunkGeneratorMixin {
	private static final String CONSTRUCTOR = "<init>(Lnet/minecraft/world/level/biome/BiomeSource;Ljava/util/function/Function;)V";
	@Shadow
	@Final
	@Mutable
	private Supplier<List<FeatureSorter.StepFeatureData>> featuresPerStep;

	@WrapOperation(method = CONSTRUCTOR, at = @At(value = "INVOKE",
			target = "Lcom/google/common/base/Suppliers;memoize(Lcom/google/common/base/Supplier;)Lcom/google/common/base/Supplier;"))
	private com.google.common.base.Supplier<?> ffml$notRemembered(com.google.common.base.Supplier<?> computed, Operation<?> memoize) {
		return computed;
	}

	@Inject(method = CONSTRUCTOR, at = @At("TAIL"))
	private void ffml$remember(CallbackInfo info) {
		featuresPerStep = Lazy.of(featuresPerStep);
	}
}
