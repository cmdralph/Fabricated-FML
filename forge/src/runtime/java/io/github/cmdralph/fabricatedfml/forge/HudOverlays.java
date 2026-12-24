package io.github.cmdralph.fabricatedfml.forge;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.GuiOverlayManager;
import net.minecraftforge.client.gui.overlay.NamedGuiOverlay;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Forge's list of HUD overlays, run alongside the game's drawing. The game draws its own elements, each between Forge's
 * events for it; what mods added to the list is drawn before the game's element that follows it there, and the events of an
 * element the game has nothing to draw for still fire, as on Forge. The render thread's only.
 */
public final class HudOverlays {
	private static final Logger LOGGER = LoggerFactory.getLogger("fabricated-fml");
	private static final VanillaGuiOverlay[] VANILLA = VanillaGuiOverlay.values();

	private static ForgeGui gui;
	private static GuiGraphics graphics;
	private static float partialTick;
	private static List<NamedGuiOverlay> overlays = List.of();
	/** The first entry of the list that has not had its turn. */
	private static int next;

	private HudOverlays() {
	}

	public static void begin(ForgeGui hud, GuiGraphics target, float delta) {
		gui = hud;
		graphics = target;
		partialTick = delta;
		overlays = GuiOverlayManager.getOverlays();
		next = 0;
	}

	/**
	 * Before the game draws the element. False when a mod cancelled it or its listener failed, and then there is no
	 * {@link #after}; true also outside a frame that {@link #begin} opened, so that the game's drawing does not depend on this.
	 */
	public static boolean before(VanillaGuiOverlay element) {
		if (gui == null) return true;
		NamedGuiOverlay entry = element.type();
		passUpTo(element);
		if (next < overlays.size() && overlays.get(next) == entry) next++;
		try {
			if (pre(entry)) return false;
		} catch (RuntimeException e) {
			failed(entry, e);
			return false;
		}
		// Forge sets the drawing up anew for each of these, whatever a listener left behind
		if (element.ordinal() <= VanillaGuiOverlay.ITEM_NAME.ordinal()) restore();
		// Forge draws this bar with blending off. For the jump bar ForgeGui's own method turns it off.
		if (element == VanillaGuiOverlay.EXPERIENCE_BAR) RenderSystem.disableBlend();
		return true;
	}

	/** After the game drew the element that {@link #before} let through. */
	public static void after(VanillaGuiOverlay element) {
		if (gui == null) return;
		try {
			post(element.type());
		} catch (RuntimeException e) {
			failed(element.type(), e);
		}
	}

	/** Posts what Forge asks mods while it draws the element, where a listener that fails is the element's failure. */
	public static void ask(VanillaGuiOverlay element, Event event) {
		try {
			MinecraftForge.EVENT_BUS.post(event);
		} catch (RuntimeException e) {
			failed(element.type(), e);
		}
	}

	/** The game's drawing of the element threw, as a mod's code that runs in it may. Forge logs that and draws on. */
	public static void failed(VanillaGuiOverlay element, RuntimeException e) {
		failed(element.type(), e);
	}

	/** Gives everything ahead of the element in the list its turn. An element that has had its turn moves nothing. */
	public static void passUpTo(VanillaGuiOverlay element) {
		if (gui == null) return;
		int end = overlays.indexOf(element.type());
		boolean drew = false;
		while (next < end) drew |= draw(overlays.get(next++));
		if (drew) restore();
	}

	public static void end() {
		if (gui == null) return;
		while (next < overlays.size()) draw(overlays.get(next++));
		restore();
		gui = null;
		graphics = null;
	}

	/** The turn of an entry the game draws nothing for. Returns whether it may have changed how things are drawn. */
	private static boolean draw(NamedGuiOverlay entry) {
		try {
			if (pre(entry)) return true;
			boolean drew = drawOwn(entry);
			post(entry);
			return drew;
		} catch (RuntimeException e) {
			failed(entry, e);
			return true;
		}
	}

	private static void failed(NamedGuiOverlay entry, RuntimeException e) {
		LOGGER.error("Error rendering overlay '{}'", entry.id(), e);
	}

	/** What the entry draws where the game drew nothing: a mod's overlay, and the parts of Forge's own the game lacks. */
	private static boolean drawOwn(NamedGuiOverlay entry) {
		Minecraft game = Minecraft.getInstance();
		if (entry == VanillaGuiOverlay.HELMET.type()) {
			drawHelmet(game);
		} else if (entry == VanillaGuiOverlay.DEBUG_TEXT.type()) {
			// with the debug screen closed, mods' lines still show; in the demo the game has its own line there
			if (game.options.renderDebug || game.isDemo()) return false;
			entry.overlay().render(gui, graphics, partialTick, graphics.guiWidth(), graphics.guiHeight());
		} else if (isMods(entry)) {
			gui.setupOverlayRenderState(true, false);
			entry.overlay().render(gui, graphics, partialTick, graphics.guiWidth(), graphics.guiHeight());
		} else {
			return false;
		}
		return true;
	}

	/** The overlay a mod's item draws over the view while it is worn. */
	private static void drawHelmet(Minecraft game) {
		Player player = game.player;
		if (player == null || !game.options.getCameraType().isFirstPerson()) return;
		ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
		if (helmet.isEmpty() || helmet.is(Blocks.CARVED_PUMPKIN.asItem())) return;
		IClientItemExtensions.of(helmet).renderHelmetOverlay(helmet, player, graphics.guiWidth(), graphics.guiHeight(), partialTick);
	}

	private static boolean isMods(NamedGuiOverlay entry) {
		for (VanillaGuiOverlay element : VANILLA) {
			if (element.type() == entry) return false;
		}
		return true;
	}

	/** Puts back what the game's next element expects, whatever an overlay or a listener left behind. */
	public static void restore() {
		if (graphics == null) return;
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.enableDepthTest();
		graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
	}

	private static boolean pre(NamedGuiOverlay entry) {
		return MinecraftForge.EVENT_BUS.post(new RenderGuiOverlayEvent.Pre(Minecraft.getInstance().getWindow(), graphics, partialTick, entry));
	}

	private static void post(NamedGuiOverlay entry) {
		MinecraftForge.EVENT_BUS.post(new RenderGuiOverlayEvent.Post(Minecraft.getInstance().getWindow(), graphics, partialTick, entry));
	}
}
