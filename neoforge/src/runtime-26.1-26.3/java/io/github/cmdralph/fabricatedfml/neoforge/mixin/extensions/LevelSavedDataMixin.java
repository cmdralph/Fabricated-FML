package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hooks of the constructors fill it; the generator can't give it a first value. */
@Mixin(SavedDataStorage.class)
abstract class LevelSavedDataMixin {
	public ServerLevel level;
}
