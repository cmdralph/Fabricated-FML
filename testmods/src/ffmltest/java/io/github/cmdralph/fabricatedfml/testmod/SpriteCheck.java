package io.github.cmdralph.fabricatedfml.testmod;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/** A method NeoForge adds that reads private members of the game, which no access transformer of NeoForge's opens. */
public final class SpriteCheck {
	private SpriteCheck() {
	}

	/** Reads a pixel in the second frame of the water, which is nowhere fully transparent. */
	public static void pixel(Level level) {
		TextureAtlasSprite water = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS)
				.getSprite(Identifier.withDefaultNamespace("block/water_still"));
		String problem = "a sprite has no method to read a pixel";
		for (Method method : TextureAtlasSprite.class.getMethods()) {
			// getPixelRGBA before Minecraft 26.3, getPixelARGB since.
			if (!method.getName().startsWith("getPixel")) {
				continue;
			}
			try {
				problem = (int) method.invoke(water, 1, 0, 0) != 0 ? null : "the pixel is empty";
			} catch (InvocationTargetException e) {
				problem = method.getName() + " threw " + e.getCause();
			} catch (IllegalAccessException e) {
				problem = e.toString();
			}
		}
		Checks.report("pixel", level, problem);
	}
}
