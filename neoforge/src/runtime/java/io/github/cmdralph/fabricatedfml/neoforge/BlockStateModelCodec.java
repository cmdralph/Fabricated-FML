package io.github.cmdralph.fabricatedfml.neoforge;

import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.neoforged.neoforge.client.model.block.CustomUnbakedBlockStateModel;
import org.slf4j.Logger;

/**
 * Reads the models of a block state in NeoForge's format and in Fabric API's. Both let a mod add kinds of models, NeoForge
 * under the key {@code type} and Fabric API under {@code fabric:type}, and each brings a codec that ignores the other's.
 *
 * @param fabric   reads the game's models and Fabric API's
 * @param neoForge reads the game's models and NeoForge's
 */
public record BlockStateModelCodec<M extends BlockStateModel.Unbaked>(Codec<M> fabric, Codec<M> neoForge) implements Codec<M> {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final String NEOFORGE_KEY = "type";
	private static final String FABRIC_KEY = "fabric:type";

	/** A file for both loaders may have both keys, and only the one of the loader its mod is for has a meaning here. */
	@Override
	public <T> DataResult<Pair<M, T>> decode(DynamicOps<T> ops, T input) {
		if (!has(ops, input, NEOFORGE_KEY)) return fabric.decode(ops, input);
		DataResult<Pair<M, T>> read = neoForge.decode(ops, input);
		if (read.isSuccess()) return read;
		DataResult<Pair<M, T>> other = fabric.decode(ops, input);
		if (other.isError()) return read;
		if (!has(ops, input, FABRIC_KEY)) {
			LOGGER.warn("The type of a block state's model is ignored: {}", read.error().orElseThrow().message());
		}
		return other;
	}

	@Override
	public <T> DataResult<T> encode(M model, DynamicOps<T> ops, T prefix) {
		return (isNeoForge(model) ? neoForge : fabric).encode(model, ops, prefix);
	}

	/** Whether a model, or one of a list, has a key. */
	private static <T> boolean has(DynamicOps<T> ops, T input, String key) {
		return ops.getMap(input).result().map(model -> model.get(key) != null)
				.orElseGet(() -> ops.getStream(input).result().stream().flatMap(models -> models).anyMatch(model -> has(ops, model, key)));
	}

	private static boolean isNeoForge(BlockStateModel.Unbaked model) {
		return model instanceof CustomUnbakedBlockStateModel || model instanceof WeightedVariants.Unbaked weighted
				&& weighted.entries().unwrap().stream().anyMatch(entry -> isNeoForge(entry.value()));
	}
}
