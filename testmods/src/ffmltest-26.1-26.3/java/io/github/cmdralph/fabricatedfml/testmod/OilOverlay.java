package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.jspecify.annotations.Nullable;

/** The mod's fluid says what covers the screen of a player whose eyes are in it. */
final class OilOverlay {
	private OilOverlay() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(RegisterClientExtensionsEvent.class, event -> event.registerFluidType(new IClientFluidTypeExtensions() {
			@Override
			public @Nullable Identifier getRenderOverlayTexture(Minecraft minecraft) {
				RenderCheck.overlayAsked();
				return null;
			}
		}, Oil.TYPE.get()));
	}
}
