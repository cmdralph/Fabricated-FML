package io.github.cmdralph.fabricatedfml.forge;

import java.util.ArrayList;
import java.util.List;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import net.fabricmc.fabric.api.tag.v1.FabricTagFile;
import net.fabricmc.fabric.impl.tag.TagFileHooks;
import net.minecraft.tags.TagEntry;
import net.minecraft.tags.TagFile;

/**
 * Forge's {@code remove} list of a tag file, beside Fabric API's {@code fabric:remove}. Both mean the same, so Forge's
 * entries are handed to Fabric API, which takes them out of the tag.
 */
public final class TagRemovals {
	private TagRemovals() {
	}

	public static Codec<TagFile> reading(Codec<TagFile> base) {
		return Codec.of(base, new Decoder<TagFile>() {
			@Override
			public <T> DataResult<Pair<TagFile, T>> decode(DynamicOps<T> ops, T input) {
				return base.decode(ops, input).flatMap(read -> ops.get(input, "remove").result()
						.map(list -> TagEntry.CODEC.listOf().parse(ops, list).map(removed -> {
							add(read.getFirst(), removed);
							return read;
						}))
						.orElseGet(() -> DataResult.success(read)));
			}
		});
	}

	/** Adds to the entries that Fabric API takes out of the tag for this file. */
	public static void add(TagFile file, List<TagEntry> removed) {
		List<TagEntry> all = new ArrayList<>(((FabricTagFile) (Object) file).remove());
		all.addAll(removed);
		((TagFileHooks) (Object) file).fabric_setRemove(all);
	}
}
