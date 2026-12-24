package io.github.cmdralph.fabricatedfml.core.translate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinChecker;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinLevel;

/**
 * What the installed Fabric mods change in the game's classes. They are not checked, but a mod may use what one of them
 * adds, and must not be left out for it.
 */
public final class InstalledMods {
	/**
	 * @param name         its id
	 * @param mixinConfigs those for this side
	 * @param tweaker      the path of its class tweaker or access widener, or null
	 * @param files        a file of the mod by its path as Fabric Loader reads it, or null where it has none
	 * @param mixinLevel   the {@link MixinLevel} by whose rules Fabric Loader has Mixin run its mixins
	 * @param onClassPath  a file as Java's class loader gives it from the mod, which is how Mixin reads one: a jar may hold
	 *                     other copies for newer versions of Java; null where it has none
	 */
	public record Installed(String name, List<String> mixinConfigs, String tweaker, Function<String, byte[]> files, int mixinLevel,
			Function<String, byte[]> onClassPath) {
		/** A mod whose files are the same however they are read. */
		public Installed(String name, List<String> mixinConfigs, String tweaker, Function<String, byte[]> files, int mixinLevel) {
			this(name, mixinConfigs, tweaker, files, mixinLevel, files);
		}

		/** And whose mixins go by the latest rules. */
		public Installed(String name, List<String> mixinConfigs, String tweaker, Function<String, byte[]> files) {
			this(name, mixinConfigs, tweaker, files, MixinLevel.LATEST);
		}
	}

	private InstalledMods() {
	}

	/**
	 * What their mixins add, as {@link World#additions} takes it, the same whatever order the mods are in.
	 *
	 * @param world the game's classes and theirs
	 */
	public static Map<String, List<String>> additions(List<Installed> mods, ClassIndex world, boolean client) {
		Map<String, List<String>> additions = new HashMap<>();
		for (Installed mod : mods) {
			MixinChecker mixins = new MixinChecker(world, name -> mod.onClassPath().apply(name + ".class"), name -> false, client,
					mod.mixinLevel());
			for (String config : mod.mixinConfigs()) {
				mixins.additions(config, mod.onClassPath().apply(config), mod.onClassPath())
						.forEach((target, added) -> additions.computeIfAbsent(target, key -> new ArrayList<>()).addAll(added));
			}
		}
		additions.values().removeIf(List::isEmpty);
		additions.replaceAll((target, added) -> added.stream().distinct().sorted().toList());
		return additions;
	}

	/** What they open, and the interfaces they give to classes. */
	public static ClassTweaks tweaks(List<Installed> mods) {
		ClassTweaks tweaks = new ClassTweaks();
		for (Installed mod : mods) {
			byte[] text = mod.tweaker() == null ? null : mod.files().apply(mod.tweaker());
			if (text != null) tweaks.addAll(ClassTweaks.readFabrics(new String(text, StandardCharsets.UTF_8)));
		}
		return tweaks;
	}
}
