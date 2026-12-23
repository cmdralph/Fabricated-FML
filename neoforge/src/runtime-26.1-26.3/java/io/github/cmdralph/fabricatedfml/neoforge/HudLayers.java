package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;
import net.neoforged.neoforge.client.gui.GuiLayerManager;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Draws NeoForge's layers around the game's own HUD. The game draws its elements itself, where Fabric API's changes to
 * them are; before each one, the layers that mods registered ahead of it are drawn, and the element gets the events of the
 * layer that stands for it. A layer a mod put in the place of the game's, or around it, is drawn instead.
 *
 * <p>Also keeps NeoForge's heights of the status bars: the game's bars are moved up by what mods' layers took.
 */
public final class HudLayers {
	/** Where both stacks of status bars start above the bottom of the screen. */
	public static final int BARS = 39;

	private final List<GuiLayerManager.NamedLayer> layers;
	private final Map<Identifier, GuiLayer> games = new HashMap<>();
	private final Map<Identifier, Integer> places = new HashMap<>();
	/** The layers of the game whose elements it has come to in this frame. */
	private final Set<Identifier> begun = new HashSet<>();
	private GuiGraphicsExtractor graphics;
	private DeltaTracker delta;
	private boolean started;
	private boolean cancelled;
	private boolean shifted;
	private int next;
	private Identifier current;
	private GuiLayer drawn;
	private int gameLeft;
	private int gameRight;

	/** @param layers the manager's list while it holds the game's layers only */
	public HudLayers(List<GuiLayerManager.NamedLayer> layers) {
		this.layers = layers;
		layers.forEach(layer -> games.put(layer.name(), layer.layer()));
	}

	public void frame(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		this.graphics = graphics;
		this.delta = delta;
		started = false;
		begun.clear();
		next = 0;
		gameLeft = 0;
		gameRight = 0;
	}

	/** Whether the game is to draw the element of layer {@code name}; {@link #end} then follows. */
	public boolean begin(Identifier name) {
		return begin(name, name);
	}

	/** As {@link #begin(Identifier)}, for an element the game draws before those of the layers from {@code upTo} on. */
	public boolean begin(Identifier name, Identifier upTo) {
		start();

		if (cancelled) {
			return false;
		}

		drawUpTo(places.getOrDefault(upTo, 0));
		Integer place = places.get(name);

		if (place == null) {
			return true;
		}

		begun.add(name);

		if (name.equals(upTo)) {
			next = Math.max(next, place + 1);
		}

		GuiLayer layer = layers.get(place).layer();

		if (layer != games.get(name)) {
			draw(name, layer);
			return false;
		}

		if (NeoForge.EVENT_BUS.post(new RenderGuiLayerEvent.Pre(graphics, delta, name, layer)).isCanceled()) {
			return false;
		}

		current = name;
		drawn = layer;
		return true;
	}

	public void end() {
		NeoForge.EVENT_BUS.post(new RenderGuiLayerEvent.Post(graphics, delta, current, drawn));
	}

	/** Draws what is left, at the end of the HUD. */
	public void finish() {
		start();

		if (!cancelled) {
			drawUpTo(layers.size());
			NeoForge.EVENT_BUS.post(new RenderGuiEvent.Post(graphics, delta));
		}
	}

	/** Moves what follows up by what mods' layers added to a stack of bars that is {@code height} high. */
	public void raiseLeft(int height) {
		raise(height - BARS - gameLeft);
	}

	/** As {@link #raiseLeft}, for the right stack. */
	public void raiseRight(int height) {
		raise(height - BARS - gameRight);
	}

	/** Moves what follows up, until {@link #lower}. */
	public void raise(int by) {
		shifted = by > 0;

		if (shifted) {
			graphics.pose().pushMatrix();
			graphics.pose().translate(0.0F, -by);
		}
	}

	public void lower() {
		if (shifted) {
			graphics.pose().popMatrix();
			shifted = false;
		}
	}

	/** Notes that the game's own bars took {@code height} more of the left stack. */
	public void tookLeft(int height) {
		gameLeft += height;
	}

	public void tookRight(int height) {
		gameRight += height;
	}

	private void start() {
		if (started) {
			return;
		}

		started = true;

		// Mods register after the game, so the places are only known from the first frame on.
		if (places.size() != layers.size()) {
			places.clear();

			for (int i = 0; i < layers.size(); i++) {
				places.put(layers.get(i).name(), i);
			}
		}

		cancelled = NeoForge.EVENT_BUS.post(new RenderGuiEvent.Pre(graphics, delta)).isCanceled();
	}

	private void drawUpTo(int end) {
		while (next < end) {
			GuiLayerManager.NamedLayer layer = layers.get(next++);

			if (!begun.contains(layer.name())) {
				draw(layer.name(), layer.layer());
			}
		}
	}

	/** A layer that is still the game's is one it has nothing to draw for in this frame, but mods are to hear of it. */
	private void draw(Identifier name, GuiLayer layer) {
		if (!NeoForge.EVENT_BUS.post(new RenderGuiLayerEvent.Pre(graphics, delta, name, layer)).isCanceled()) {
			if (layer != games.get(name)) {
				layer.render(graphics, delta);
			}

			NeoForge.EVENT_BUS.post(new RenderGuiLayerEvent.Post(graphics, delta, name, layer));
		}
	}
}
