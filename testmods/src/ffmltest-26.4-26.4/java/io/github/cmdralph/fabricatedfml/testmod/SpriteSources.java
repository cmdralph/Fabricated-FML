package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Sprite source types are a registry from 26.4 on. */
final class SpriteSources {
	private SpriteSources() {
	}

	static void register(IEventBus modBus, Identifier id, MapCodec<? extends SpriteSource> codec) {
		DeferredRegister<MapCodec<? extends SpriteSource>> types = DeferredRegister.create(ClientRegistries.SPRITE_SOURCE_TYPE,
				id.getNamespace());
		types.register(id.getPath(), () -> codec);
		types.register(modBus);
	}
}
