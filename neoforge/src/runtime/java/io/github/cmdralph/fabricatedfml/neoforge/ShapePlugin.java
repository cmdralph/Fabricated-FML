package io.github.cmdralph.fabricatedfml.neoforge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import io.github.cmdralph.fabricatedfml.core.bytecode.AddedConstructors;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * Gives the game's classes the superclasses and constructors NeoForge gives them. Its mixins are empty and only name the
 * targets.
 */
public final class ShapePlugin implements IMixinConfigPlugin {
	private static final String TABLE = "fabricated-fml/shapes.json";

	private ClassShapes shapes;

	/** Ours is the first of all plugins for translated mods: the runtime library is added before them. */
	@Override
	public void onLoad(String mixinPackage) {
		FMLLoader.prepare();
		try (InputStream in = ShapePlugin.class.getClassLoader().getResourceAsStream(TABLE)) {
			if (in == null) throw new IOException(TABLE + " is missing");
			shapes = ClassShapes.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (JsonException e) {
			throw new IllegalStateException(TABLE + " can't be read", e);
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
		return null;
	}

	/** Before any mixin is merged: Mixin puts the first values of the fields it adds into these constructors too. */
	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
		String name = shapes.carrier(targetClass.name);
		if (name == null) return;
		try (InputStream in = ShapePlugin.class.getClassLoader().getResourceAsStream(name + ".class")) {
			if (in == null) throw new IOException(name + " is missing");
			ClassNode carrier = new ClassNode();
			new ClassReader(in.readAllBytes()).accept(carrier, 0);
			AddedConstructors.add(targetClass, carrier);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Once every mixin is merged: Mixin finds where field initialisers go by the call of the old superclass. */
	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
		shapes.apply(targetClass);
	}
}
