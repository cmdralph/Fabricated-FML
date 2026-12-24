package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.cmdralph.fabricatedfml.forge.LootReading;
import net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.storage.loot.LootDataId;
import net.minecraft.world.level.storage.loot.LootDataManager;
import net.minecraft.world.level.storage.loot.LootDataType;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What Forge's version of the loot reader does around the game's, which stays for Fabric API's load conditions. */
@Mixin(LootDataManager.class)
abstract class LootDataManagerMixin {
	@Shadow
	private Map<LootDataId<?>, ?> elements;

	@Inject(method = "lambda$scheduleElementParse$5", at = @At("HEAD"))
	private static void ffml$reading(ResourceManager resources, LootDataType<?> type, Map<?, ?> into, CallbackInfo callback) {
		LootReading.start(resources);
	}

	@Inject(method = "lambda$scheduleElementParse$5", at = @At("RETURN"))
	private static void ffml$read(ResourceManager resources, LootDataType<?> type, Map<?, ?> into, CallbackInfo callback) {
		LootReading.stop();
	}

	/**
	 * Fabric API builds every table anew once they are read, without the name by which Forge's loot modifiers know it. This
	 * is around the whole reload, so that it follows Fabric API's step.
	 */
	@WrapMethod(method = "reload")
	private CompletableFuture<Void> ffml$nameTables(PreparationBarrier barrier, ResourceManager resources, ProfilerFiller prepare,
			ProfilerFiller apply, Executor background, Executor game, Operation<CompletableFuture<Void>> original) {
		return original.call(barrier, resources, prepare, apply, background, game).thenRun(this::ffml$nameTables);
	}

	@Unique
	private void ffml$nameTables() {
		elements.forEach((key, value) -> {
			if (value instanceof LootTable table && table.getLootTableId() == null) table.setLootTableId(key.location());
		});
	}
}
