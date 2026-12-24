package io.github.cmdralph.fabricatedfml.testmod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Asks for the config folder when the first class of the game is about to load, as mods with settings for their mixins do. */
public final class EarlyPlugin implements IMixinConfigPlugin {
	private static @Nullable String problem = "the mixin plugin was never loaded";

	static @Nullable String problem() {
		return problem;
	}

	@Override
	public void onLoad(String mixinPackage) {
		Path folder = FMLPaths.CONFIGDIR.get();
		problem = folder != null && Files.isDirectory(folder) ? null : "the mixin plugin was told the config folder is " + folder;
	}

	@Override
	public @Nullable String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String target, String mixin) {
		return true;
	}

	@Override
	public void acceptTargets(Set<String> mine, Set<String> others) {
	}

	@Override
	public @Nullable List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
	}

	@Override
	public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
	}
}
