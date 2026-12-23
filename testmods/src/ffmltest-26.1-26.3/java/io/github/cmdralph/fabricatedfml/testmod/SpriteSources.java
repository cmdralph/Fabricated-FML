package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterSpriteSourcesEvent;

/** Sprite source types are named by an event up to 26.3. */
final class SpriteSources {
	private SpriteSources() {
	}

	static void register(IEventBus modBus, Identifier id, MapCodec<? extends SpriteSource> codec) {
		modBus.addListener(RegisterSpriteSourcesEvent.class, event -> event.register(id, codec));
	}
}
