package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The profiles of the debug screen as a map that mods' entries can join. The keys' type differs between versions. */
@Mixin(DebugScreenEntries.class)
public abstract class DebugScreenEntriesMixin {
	@Shadow
	@Final
	@Mutable
	public static Map<DebugScreenProfile, Map<?, DebugScreenEntryStatus>> PROFILES;

	private static Map<DebugScreenProfile, Map<?, DebugScreenEntryStatus>> PROFILES_MUTABLE;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$openProfiles(CallbackInfo info) {
		PROFILES_MUTABLE = new HashMap<>(PROFILES);
		PROFILES = Collections.unmodifiableMap(PROFILES_MUTABLE);
	}
}
