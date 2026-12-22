package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.io.IOException;
import java.io.Reader;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.StrictJsonParser;
import net.neoforged.neoforge.common.conditions.ConditionalOps;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** The reading of a folder of JSON files, with their load conditions, for listeners that aren't of this class. */
@Mixin(SimpleJsonResourceReloadListener.class)
public abstract class SimpleJsonResourceReloadListenerMixin {
	@Shadow
	@Final
	private static Logger LOGGER;

	public static <T> Map<Identifier, T> scanDirectory(ResourceManager manager, FileToIdConverter lister, DynamicOps<JsonElement> ops,
			Codec<T> codec, Map<Identifier, T> result) {
		Codec<Optional<T>> conditional = ConditionalOps.createConditionalCodec(codec);
		lister.listMatchingResources(manager).forEach((file, resource) -> ffml$read(lister.fileToId(file), file, resource, ops, conditional, result));
		return result;
	}

	private static <T> void ffml$read(Identifier id, Identifier file, Resource resource, DynamicOps<JsonElement> ops,
			Codec<Optional<T>> codec, Map<Identifier, T> result) {
		try (Reader reader = resource.openAsReader()) {
			codec.parse(ops, StrictJsonParser.parse(reader))
					.ifSuccess(value -> ffml$add(id, file, value, result))
					.ifError(error -> LOGGER.error("Couldn't parse data file '{}' from '{}': {}", id, file, error));
		} catch (IllegalArgumentException | IOException | JsonParseException e) {
			LOGGER.error("Couldn't parse data file '{}' from '{}'", id, file, e);
		}
	}

	private static <T> void ffml$add(Identifier id, Identifier file, Optional<T> value, Map<Identifier, T> result) {
		if (value.isEmpty()) {
			LOGGER.debug("Skipping data file '{}' from '{}': its conditions aren't met", id, file);
		} else if (result.putIfAbsent(id, value.get()) != null) {
			throw new IllegalStateException("Duplicate data file ignored with ID " + id);
		}
	}
}
