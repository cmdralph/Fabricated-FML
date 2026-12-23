package io.github.cmdralph.fabricatedfml.neoforge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import io.github.cmdralph.fabricatedfml.core.enums.EnumExtender;
import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPlan;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * Adds the constants that mods add to enums, as FML does while the enum's class loads. Its mixins are written by the
 * launcher, empty, and only name the targets.
 */
public final class EnumPlugin implements IMixinConfigPlugin {
	private static final String TABLE = "fabricated-fml/enums.json";

	/** Empty when no mod adds a constant, and then there is no table either. */
	private Map<String, EnumPlan.Target> plan = Map.of();
	private EnumTable table = EnumTable.EMPTY;

	@Override
	public void onLoad(String mixinPackage) {
		try {
			String planned = read(EnumPlan.PATH);
			if (planned == null) return;
			plan = EnumPlan.read(planned);
			String known = read(TABLE);
			if (known == null) throw new IOException(TABLE + " is missing");
			table = EnumTable.parse(known);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (JsonException e) {
			throw new IllegalStateException("What says which constants mods add can't be read", e);
		}
	}

	private static String read(String path) throws IOException {
		try (InputStream in = EnumPlugin.class.getClassLoader().getResourceAsStream(path)) {
			return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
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
		// The client's enums aren't there on a server.
		return plan.entrySet().stream().filter(target -> loader.getResource(target.getKey() + ".class") != null)
				.map(target -> target.getValue().mixin()).toList();
	}

	/** Before any mixin is merged, as FML does: a mixin at the end of the static initialiser finds the constants there. */
	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
		EnumPlan.Target target = plan.get(targetClass.name);
		if (target == null) return;
		EnumInfo about = table.enums().get(targetClass.name);
		if (about == null) about = EnumInfo.of(targetClass, table.api());
		EnumExtender.extend(targetClass, target.entries(), about, table.api());
	}

	/** Once every mixin is merged: a mixin of ours gives the game's enums the method that answers. */
	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
		if (plan.containsKey(targetClass.name)) EnumExtender.answer(targetClass, table.api());
	}
}
