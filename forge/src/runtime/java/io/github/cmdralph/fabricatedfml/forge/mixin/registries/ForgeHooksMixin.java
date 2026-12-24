package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Deque;

import com.google.gson.JsonObject;
import net.minecraft.util.GsonHelper;
import net.minecraftforge.common.ForgeHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge numbers the pools of a loot table as it loads it, and refuses to read one at any other time. Fabric mods read tables
 * of their own, also through Fabric API: a pool without a name stays without one there.
 */
@Mixin(value = ForgeHooks.class, remap = false)
abstract class ForgeHooksMixin {
	@Shadow
	@Final
	private static ThreadLocal<Deque<?>> lootContext;

	@Inject(method = "readPoolName", at = @At("HEAD"), cancellable = true)
	private static void ffml$outsideLoading(JsonObject json, CallbackInfoReturnable<String> info) {
		Deque<?> loading = lootContext.get();
		if (loading == null || loading.isEmpty()) info.setReturnValue(GsonHelper.getAsString(json, "name", null));
	}
}
