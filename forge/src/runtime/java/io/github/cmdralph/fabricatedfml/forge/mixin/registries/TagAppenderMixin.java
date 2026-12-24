package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import io.github.cmdralph.fabricatedfml.forge.ModIdHolder;
import org.spongepowered.asm.mixin.Mixin;

/**
 * {@code modId} and {@code getModID} are Forge's, and here ({@code by-hand.txt}) because the game's constructor, which Fabric
 * API's providers call, cannot be told the mod.
 */
@Mixin(targets = "net.minecraft.data.tags.TagsProvider$TagAppender", priority = 900)
abstract class TagAppenderMixin implements ModIdHolder {
	private String modId = "vanilla";

	public String getModID() {
		return modId;
	}

	@Override
	public void ffml$modId(String id) {
		modId = id;
	}
}
