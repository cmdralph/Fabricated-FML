package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import com.google.gson.JsonParseException;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModFileInfo;
import net.minecraftforge.server.LanguageHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On a server Fabric leaves out the packs of mods that have no data, and their language files with them. */
@Mixin(LanguageHook.class)
abstract class LanguageHookMixin {
	@Shadow
	private static void loadLocaleData(InputStream stream) {
		throw new AssertionError();
	}

	@Inject(method = "loadLanguage", at = @At("HEAD"))
	private static void ffml$everyMod(String language, MinecraftServer server, CallbackInfo info) {
		for (IModFileInfo mod : ModList.get().getModFiles()) {
			Path assets = mod.getFile().findResource("assets");
			if (!Files.isDirectory(assets)) continue;
			List<Path> files;
			try (Stream<Path> namespaces = Files.list(assets)) {
				files = namespaces.map(namespace -> namespace.resolve("lang").resolve(language + ".json")).filter(Files::isRegularFile).toList();
			} catch (IOException e) {
				LogUtils.getLogger().warn("The languages of {} can't be read", mod.getFile().getFileName(), e);
				continue;
			}
			for (Path file : files) {
				try {
					loadLocaleData(Files.newInputStream(file));
				} catch (IOException | JsonParseException | IllegalStateException e) {
					LogUtils.getLogger().warn("Skipped the language file {} of {}", file, mod.getFile().getFileName(), e);
				}
			}
		}
	}
}
