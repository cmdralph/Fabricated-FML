package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

import com.google.gson.JsonParseException;
import com.mojang.logging.LogUtils;
import io.github.cmdralph.fabricatedfml.neoforge.Languages;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.server.LanguageHook;
import net.neoforged.neoforgespi.language.IModFileInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On a server Fabric leaves out the packs of mods that have no data, and their language files with them. */
@Mixin(LanguageHook.class)
abstract class LanguageHookMixin {
	@Shadow
	private static Map<String, String> modTable;
	@Shadow
	private static Map<String, Component> modComponentTable;

	@Inject(method = "loadLanguage", at = @At("HEAD"))
	private static void ffml$everyMod(String language, MinecraftServer server, CallbackInfo info) {
		for (IModFileInfo mod : ModList.get().getModFiles()) {
			mod.getFile().getContents().visitContent("assets", (path, resource) -> {
				if (!path.endsWith("/lang/" + language + ".json") || path.split("/").length != 4) return;
				try (InputStream in = resource.open()) {
					Languages.loadFromJson(in, modTable::put, modComponentTable::put);
				} catch (IOException | JsonParseException | IllegalStateException e) {
					LogUtils.getLogger().warn("Skipped the language file {} of {}", path, mod.getFile().getFileName(), e);
				}
			});
		}
	}
}
