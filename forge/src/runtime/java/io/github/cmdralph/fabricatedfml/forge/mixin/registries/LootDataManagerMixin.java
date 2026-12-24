package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

import com.google.common.collect.ImmutableMap;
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

	/** The tables that a mod took away as Forge's event came for them. */
	@Unique
	private Set<LootDataId<?>> ffml$takenAway = Set.of();

	@Inject(method = "lambda$scheduleElementParse$5", at = @At("HEAD"))
	private static void ffml$reading(ResourceManager resources, LootDataType<?> type, Map<?, ?> into, CallbackInfo callback) {
		LootReading.start(resources);
	}

	@Inject(method = "lambda$scheduleElementParse$5", at = @At("RETURN"))
	private static void ffml$read(ResourceManager resources, LootDataType<?> type, Map<?, ?> into, CallbackInfo callback) {
		LootReading.stop();
	}

	@Inject(method = "apply", at = @At("TAIL"))
	private void ffml$noteTakenAway(Map<?, ?> read, CallbackInfo callback) {
		ffml$takenAway = elements.entrySet().stream().filter(entry -> entry.getValue() == LootTable.EMPTY).map(Map.Entry::getKey)
				.collect(Collectors.toUnmodifiableSet());
	}

	/**
	 * Fabric API builds every table anew once they are read, without the name by which Forge's loot modifiers know it, and
	 * makes one of its own of a table that was taken away. This is around the whole reload, so that it follows that step.
	 */
	@WrapMethod(method = "reload")
	private CompletableFuture<Void> ffml$nameTables(PreparationBarrier barrier, ResourceManager resources, ProfilerFiller prepare,
			ProfilerFiller apply, Executor background, Executor game, Operation<CompletableFuture<Void>> original) {
		return original.call(barrier, resources, prepare, apply, background, game).thenRun(this::ffml$afterFabric);
	}

	@Unique
	private void ffml$afterFabric() {
		Map<LootDataId<?>, Object> all = new LinkedHashMap<>(elements);
		all.replaceAll((key, value) -> {
			if (!(value instanceof LootTable table) || table == LootTable.EMPTY) return value;
			// Unless a Fabric mod has put something in it.
			if (ffml$takenAway.contains(key) && ((LootTableAccess) table).ffml$pools().length == 0) return LootTable.EMPTY;
			if (table.getLootTableId() == null) table.setLootTableId(key.location());
			return table;
		});
		elements = ImmutableMap.copyOf(all);
	}
}
