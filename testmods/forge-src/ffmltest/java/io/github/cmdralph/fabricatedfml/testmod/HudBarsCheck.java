package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.level.GameType;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * Where the game's bars are drawn when a mod's overlay, or a cancelled bar, changes the heights Forge counts, judged by the
 * icons that are drawn, as a mixin tells them. The client plays in survival for it, with armor, two rows of health and
 * little air, and at the end with all its air on a mount.
 */
public final class HudBarsCheck {
	private enum Case {
		NONE, MODS_BARS, NO_HEALTH, MOUNT, MOUNT_BARS
	}

	/** An icon of the game's sheet: where it is in the sheet, and how high it was drawn. */
	private record Icon(int u, int v, int y) {
	}

	private static final List<Icon> FRAME = new ArrayList<>();
	private static List<Icon> last = List.of();
	private static Case running = Case.NONE;
	private static int frames; // of the running case
	private static int height;
	private static float @Nullable [] heartsColor;
	private static @Nullable Boolean experienceBlended;

	private static @Nullable GameType mode;
	private static double armor;
	private static double health;
	private static int since; // the tick of the step at which the case began
	private static @Nullable String problem;

	private HudBarsCheck() {
	}

	/** Told by a mixin of each icon of the game's sheet. */
	public static void blitted(int u, int v, int y) {
		if (running != Case.NONE) FRAME.add(new Icon(u, v, y));
	}

	/** Told by a mixin as the hearts are drawn. */
	public static void hearts() {
		if (running == Case.MODS_BARS) heartsColor = RenderSystem.getShaderColor().clone();
	}

	/** Told by a mixin as the experience bar is drawn, which Forge draws with blending off. */
	public static void experienceBar() {
		if (running == Case.MODS_BARS) experienceBlended = GL11.glIsEnabled(GL11.GL_BLEND);
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterGuiOverlaysEvent.class, event -> {
			event.registerBelow(VanillaGuiOverlay.PLAYER_HEALTH.id(), "bars_left", (gui, graphics, partialTick, width, tall) -> {
				if (running == Case.MODS_BARS || running == Case.NO_HEALTH) gui.leftHeight += 10;
			});
			event.registerAbove(VanillaGuiOverlay.FOOD_LEVEL.id(), "bars_right", (gui, graphics, partialTick, width, tall) -> {
				if (running == Case.MODS_BARS || running == Case.MOUNT_BARS) gui.rightHeight += 10;
			});
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiOverlayEvent.Pre.class, event -> {
			if (running == Case.NO_HEALTH && event.getOverlay() == VanillaGuiOverlay.PLAYER_HEALTH.type()) event.setCanceled(true);
			// What a listener leaves set is not to reach the hearts, which come after the armor here.
			if (running == Case.MODS_BARS && event.getOverlay() == VanillaGuiOverlay.ARMOR_LEVEL.type()) {
				RenderSystem.setShaderColor(0, 1, 0, 1);
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiEvent.Pre.class, event -> FRAME.clear());
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiEvent.Post.class, event -> {
			last = List.copyOf(FRAME);
			height = event.getWindow().getGuiScaledHeight();
			frames++;
		});
		ClientChecks.step("hudbars", HudBarsCheck::step);
	}

	private static boolean step(Minecraft minecraft, ClientLevel level, int tick) {
		AttributeInstance armorValue = minecraft.player.getAttribute(Attributes.ARMOR);
		AttributeInstance maxHealth = minecraft.player.getAttribute(Attributes.MAX_HEALTH);
		if (tick == 0) {
			mode = minecraft.gameMode.getPlayerMode();
			armor = armorValue.getBaseValue();
			health = maxHealth.getBaseValue();
			problem = null;
			experienceBlended = null;
			minecraft.gameMode.setLocalMode(GameType.SURVIVAL);
			armorValue.setBaseValue(10);
			maxHealth.setBaseValue(40);
			minecraft.player.setAirSupply(100);
			enter(Case.MODS_BARS, tick);
			return false;
		}
		// out of water it fills again
		minecraft.player.setAirSupply(running == Case.MOUNT_BARS ? minecraft.player.getMaxAirSupply() : 100);
		if (frames < 2 && tick - since < 40) return false;
		String found = judge();
		if (problem == null) problem = found;
		if (running == Case.MODS_BARS) {
			enter(Case.NO_HEALTH, tick);
			return false;
		}
		if (running == Case.NO_HEALTH) {
			Horse horse = EntityType.HORSE.create(level); // the client's alone
			horse.setPos(minecraft.player.position());
			minecraft.player.startRiding(horse, true);
			enter(Case.MOUNT, tick);
			return false;
		}
		if (running == Case.MOUNT) {
			minecraft.player.setAirSupply(minecraft.player.getMaxAirSupply());
			enter(Case.MOUNT_BARS, tick);
			return false;
		}
		enter(Case.NONE, tick);
		minecraft.player.stopRiding();
		minecraft.player.setAirSupply(minecraft.player.getMaxAirSupply());
		armorValue.setBaseValue(armor);
		maxHealth.setBaseValue(health);
		minecraft.gameMode.setLocalMode(mode);
		Checks.report("hudbars", level, problem);
		return true;
	}

	private static void enter(Case next, int tick) {
		running = next;
		since = tick;
		frames = 0;
		last = List.of();
		FRAME.clear();
	}

	private static List<Integer> drawn(Predicate<Icon> which) {
		return last.stream().filter(which).map(Icon::y).distinct().toList();
	}

	private static @Nullable String judge() {
		List<Integer> hearts = drawn(icon -> icon.v() == 0 && icon.u() >= 16);
		List<Integer> armorIcons = drawn(icon -> icon.v() == 9 && icon.u() < 52);
		List<Integer> mountHearts = drawn(icon -> icon.v() == 9 && icon.u() >= 52);
		List<Integer> air = drawn(icon -> icon.v() == 18 && (icon.u() == 16 || icon.u() == 25));
		if (running == Case.MODS_BARS) {
			int lowest = hearts.stream().mapToInt(y -> y).max().orElse(0);
			if (lowest != height - 49) return at("with a mod's bar below them, the hearts", hearts);
			if (!armorIcons.equals(List.of(height - 69))) return at("over a mod's bar and two rows of health, the armor", armorIcons);
			if (!air.equals(List.of(height - 59))) return at("over the food and a mod's bar, the air", air);
			if (!Boolean.FALSE.equals(experienceBlended)) {
				return "the experience bar was drawn with blending on, or not at all: " + experienceBlended;
			}
			return Arrays.equals(heartsColor, new float[] { 1, 1, 1, 1 }) ? null
					: "the hearts were drawn in the color a listener of the armor left: " + Arrays.toString(heartsColor);
		}
		if (running == Case.NO_HEALTH) {
			if (!hearts.isEmpty()) return at("cancelled, the hearts", hearts);
			return armorIcons.equals(List.of(height - 49)) ? null : at("over a mod's bar in the health bar's place, the armor", armorIcons);
		}
		if (running == Case.MOUNT_BARS) {
			int lowest = mountHearts.stream().mapToInt(y -> y).max().orElse(0);
			if (!air.isEmpty()) return at("with all the player's air, the air", air);
			return lowest == height - 49 ? null : at("over a mod's bar, the mount's hearts", mountHearts);
		}
		return !air.isEmpty() && !mountHearts.isEmpty() && air.stream().noneMatch(mountHearts::contains) ? null
				: at("on a mount, the air", air) + " and the mount's hearts at " + mountHearts;
	}

	private static String at(String what, List<Integer> rows) {
		return what + " were drawn at " + rows + " on a screen " + height + " high";
	}
}
