package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.Map;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hook of the static initializer fills it. The keys' type differs between versions. */
@Mixin(DebugScreenEntries.class)
abstract class DebugScreenEntriesMixin {
	private static Map<DebugScreenProfile, Map<?, DebugScreenEntryStatus>> PROFILES_MUTABLE;
}
