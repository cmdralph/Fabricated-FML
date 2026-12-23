package io.github.cmdralph.fabricatedfml.testmod;

import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;

/** A mod's own geometry: NeoForge asks for renderers for each section and runs them while the section is built. */
public final class SectionCheck {
	private static final AtomicBoolean DRAWN = new AtomicBoolean(); // sections are built off the main thread

	private SectionCheck() {
	}

	static void register() {
		NeoForge.EVENT_BUS.addListener(AddSectionGeometryEvent.class, event -> event.addRenderer(context -> {
			context.getOrCreateChunkBuffer(ChunkSectionLayer.SOLID);
			DRAWN.set(true);
		}));
	}

	public static void check(Level level) {
		Checks.report("section", level, DRAWN.get() ? null : "no renderer given to AddSectionGeometryEvent has run");
	}
}
