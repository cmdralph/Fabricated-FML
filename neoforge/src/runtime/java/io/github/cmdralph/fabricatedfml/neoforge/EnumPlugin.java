package io.github.cmdralph.fabricatedfml.neoforge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import io.github.cmdralph.fabricatedfml.core.enums.EnumAdditions;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * Adds the constants that mods add to enums, as FML does while the enum's class loads. Its mixins are written by the
 * launcher, empty, and only name the targets. What it adds, the launcher says in {@link LaunchState}.
 */
public final class EnumPlugin implements IMixinConfigPlugin {
	/** In our own jar, which is on the class path before any that is added at launch. */
	private static final String TABLE = "fabricated-fml/enums.json";

	private EnumAdditions additions;

	/** Ours is the first of all plugins for translated mods: the runtime library is added before them. */
	@Override
	public void onLoad(String mixinPackage) {
		FMLLoader.prepare();
		try (InputStream in = EnumPlugin.class.getClassLoader().getResourceAsStream(TABLE)) {
			if (in == null) throw new IOException(TABLE + " is missing");
			additions = new EnumAdditions(LaunchState.get().enumPlan(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (JsonException e) {
			throw new IllegalStateException("What says which constants mods add can't be read", e);
		}
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		ClassLoader loader = EnumPlugin.class.getClassLoader();
		return additions.mixins(file -> loader.getResource(file) != null);
	}

	/** Before any mixin is merged, as FML does: a mixin at the end of the static initialiser finds the constants there. */
	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
		additions.extend(targetClass);
	}

	/** Once every mixin is merged: a mixin of ours gives the game's enums the method that answers. */
	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
		additions.answer(targetClass);
	}
}
