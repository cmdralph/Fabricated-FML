package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.MapCodec;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.resources.metadata.gui.GuiMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.bus.api.IEventBus;
import org.jspecify.annotations.Nullable;

/** A sprite source of a mod's own is told which metadata the atlas it is listed for asks of its sprites. */
final class SpriteSourceCheck {
	/** The atlas of assets/ffmltest/atlases/probe.json, which names the source below and nothing else. */
	private static final Identifier ATLAS = Identifier.fromNamespaceAndPath(FfmlTest.ID, "probe");

	private static @Nullable Set<MetadataSectionType<?>> told;

	private SpriteSourceCheck() {
	}

	static void register(IEventBus modBus) {
		SpriteSources.register(modBus, ATLAS, Probe.CODEC);
	}

	static @Nullable String find() {
		Set<MetadataSectionType<?>> asked = Set.of(GuiMetadataSection.TYPE);
		told = null;
		// On this thread, so that the source has run when the call returns.
		new SpriteLoader(ATLAS, 1024).loadAndStitch(Minecraft.getInstance().getResourceManager(), ATLAS, 0, Runnable::run, asked);
		return asked.equals(told) ? null : "the source was told " + told + " and not " + asked;
	}

	private record Probe() implements SpriteSource {
		private static final MapCodec<Probe> CODEC = MapCodec.unit(Probe::new);

		@Override
		public void run(ResourceManager resources, Output output) {
		}

		@Override
		public void run(ResourceManager resources, Output output, Set<MetadataSectionType<?>> additionalMetadata) {
			told = additionalMetadata;
		}

		@Override
		public MapCodec<Probe> codec() {
			return CODEC;
		}
	}
}
