package io.github.cmdralph.fabricatedfml.testmod;

import io.github.cmdralph.fabricatedfml.testmod.mixin.GameModeAccess;
import io.github.cmdralph.fabricatedfml.testmod.mixin.GameRendererAccess;
import io.github.cmdralph.fabricatedfml.testmod.mixin.GuiRendererAccess;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.CreativeModeTabSearchRegistry;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jspecify.annotations.Nullable;

/**
 * What a mod does with screens, sounds and input on a client, spread over the ticks before the client is done: it layers
 * two screens and draws in them with a renderer of its own, takes sounds away and puts others in their place, searches
 * its creative tab, and has its item go on breaking a block.
 */
public final class ScreenCheck {
	private static final int PLAY = 40;
	private static final int OPEN = 60;
	private static final int LOOK = 90;
	private static final int END = 120;

	/** What was posted around the two screens, in order. */
	private static final List<String> POSTED = new ArrayList<>();
	private static final Set<SoundInstance> STARTED = ConcurrentHashMap.newKeySet();
	private static final Set<SoundInstance> STREAMED = ConcurrentHashMap.newKeySet();
	/** The renderer that drew each state last, and every renderer that drew one. */
	private static final Map<PipState, Object> DRAWN = new HashMap<>();
	private static final Set<Object> RENDERERS = Collections.newSetFromMap(new IdentityHashMap<>());
	private static final Set<Object> CLOSED = Collections.newSetFromMap(new IdentityHashMap<>());
	private static final PipState LEFT = new PipState(4, 4);
	private static final PipState RIGHT = new PipState(24, 4);

	private static @Nullable ProbeScreen under;
	private static @Nullable ProbeScreen over;
	private static final Probe SILENCED = new Probe("ui.button.click");
	private static final Probe REPLACED = new Probe("ui.button.click");
	private static final Probe SUBSTITUTE = new Probe("ui.button.click");
	private static final Probe STREAM = new Probe("music_disc.cat");
	private static SoundEngine.@Nullable PlayResult silencedResult;
	private static boolean moved;
	private static int ticks;

	private ScreenCheck() {
	}

	public static void register(IEventBus modBus) {
		ScreenVersion.registerRenderer(modBus);
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> tick(Minecraft.getInstance()));
		NeoForge.EVENT_BUS.addListener(ScreenEvent.Render.Pre.class, ScreenCheck::before);
		NeoForge.EVENT_BUS.addListener(ScreenEvent.Render.Post.class, ScreenCheck::after);
		NeoForge.EVENT_BUS.addListener(PlaySoundEvent.class, event -> {
			if (event.getSound() == SILENCED) {
				event.setSound(null);
			} else if (event.getSound() == REPLACED) {
				event.setSound(SUBSTITUTE);
			}
		});
		NeoForge.EVENT_BUS.addListener(PlaySoundSourceEvent.class, event -> STARTED.add(event.getSound()));
		NeoForge.EVENT_BUS.addListener(PlayStreamingSourceEvent.class, event -> STREAMED.add(event.getSound()));
		NeoForge.EVENT_BUS.addListener(MovementInputUpdateEvent.class, event -> {
			var player = Minecraft.getInstance().player;
			moved |= event.getEntity() == player && event.getInput() == player.input;
		});
	}

	static void drawn(Object renderer, PipState state) {
		RENDERERS.add(renderer);
		DRAWN.put(state, renderer);
	}

	static void closed(Object renderer) {
		CLOSED.add(renderer);
	}

	private static void tick(Minecraft minecraft) {
		Level level = minecraft.level;
		// The screen shown while the world loads closes by itself, and would take ours with it.
		if (level == null || minecraft.player == null || ticks == 0 && !ScreenVersion.isClear(minecraft)) {
			return;
		}
		switch (++ticks) {
			case PLAY -> {
				silencedResult = minecraft.getSoundManager().play(SILENCED);
				minecraft.getSoundManager().play(REPLACED);
				minecraft.getSoundManager().play(STREAM);
				Checks.run("digging", level, () -> digging(minecraft));
				Checks.run("search", level, () -> search(minecraft, level));
			}
			case OPEN -> {
				under = new ProbeScreen("under");
				over = new ProbeScreen("over");
				ScreenVersion.open(minecraft, under, over);
			}
			case LOOK -> {
				Checks.run("screen", level, () -> screens());
				ScreenVersion.close(minecraft);
			}
			case END -> {
				Checks.run("pip", level, () -> pictures());
				Checks.run("pools", level, () -> pools(minecraft));
				Checks.run("sound", level, () -> sounds());
				minecraft.getSoundManager().stop(SUBSTITUTE);
				minecraft.getSoundManager().stop(STREAM);
				Checks.report("input", level, moved ? null : "the player's input was read without the event");
			}
			default -> {
			}
		}
	}

	private static void before(ScreenEvent.Render.Pre event) {
		Screen screen = event.getScreen();
		if (screen == under) {
			POSTED.add("before under");
			event.setCanceled(true);
		} else if (screen == over) {
			POSTED.add("before over");
		}
	}

	private static void after(ScreenEvent.Render.Post event) {
		Screen screen = event.getScreen();
		if (screen == under) {
			POSTED.add("after under");
		} else if (screen == over) {
			POSTED.add("after over");
			event.getGuiGraphics().submitPictureInPictureRenderState(LEFT);
			event.getGuiGraphics().submitPictureInPictureRenderState(RIGHT);
		}
	}

	private static @Nullable String screens() {
		List<String> frame = List.of("before under", "after under", "before over", "after over");
		if (POSTED.size() < frame.size() || !POSTED.subList(0, frame.size()).equals(frame)) {
			return "around the two screens was posted " + POSTED.subList(0, Math.min(8, POSTED.size()));
		}
		if (under.drawn != 0 || over.drawn == 0) {
			return "the screen under, whose drawing was cancelled, was drawn " + under.drawn + " times and the one over it " + over.drawn;
		}
		return null;
	}

	private static @Nullable String pictures() {
		if (DRAWN.size() != 2 || DRAWN.get(LEFT) == DRAWN.get(RIGHT)) {
			return "of two pictures in one frame, " + DRAWN.size() + " were drawn, by " + RENDERERS.size() + " renderers";
		}
		if (RENDERERS.size() != 2) {
			return RENDERERS.size() + " renderers were made for two pictures that stayed the same";
		}
		return CLOSED.containsAll(RENDERERS) ? null : CLOSED.size() + " of 2 renderers were closed once nothing used them";
	}

	/** NeoForge's own field, which mods read to make a renderer that draws what the game's does. */
	private static @Nullable String pools(Minecraft minecraft) {
		Set<?> known = ((GuiRendererAccess) ((GameRendererAccess) minecraft.gameRenderer).ffmltest$guiRenderer()).ffmltest$pools().keySet();
		if (!known.containsAll(List.of(PipState.class, GuiEntityRenderState.class))) {
			return "the game's renderer has pools for " + known;
		}
		try (GuiRenderer own = ScreenVersion.renderer(minecraft)) {
			known = ((GuiRendererAccess) own).ffmltest$pools().keySet();
			return known.equals(Set.of(PipState.class)) ? null : "a renderer made for one kind of picture has pools for " + known;
		}
	}

	private static @Nullable String sounds() {
		if (silencedResult != SoundEngine.PlayResult.NOT_STARTED) {
			return "a sound that was taken away was played: " + silencedResult;
		}
		if (!STARTED.contains(SUBSTITUTE) || STARTED.contains(REPLACED)) {
			return "of a sound and the one put in its place, " + (STARTED.contains(REPLACED) ? "the first" : "neither") + " started";
		}
		if (!STREAM.asked || !STREAMED.contains(STREAM)) {
			return "the sound with a stream of its own was " + (STREAM.asked ? "" : "not ") + "asked for it and "
					+ (STREAMED.contains(STREAM) ? "" : "not ") + "told of its channel";
		}
		return null;
	}

	/** The held stack is not the one the block was begun with: only the item's own word keeps the progress. */
	private static @Nullable String digging(Minecraft minecraft) {
		GameModeAccess game = (GameModeAccess) minecraft.gameMode;
		BlockPos position = game.ffmltest$destroyBlockPos();
		ItemStack item = game.ffmltest$destroyingItem();
		BlockPos block = new BlockPos(0, 9000, 0);
		game.ffmltest$setDestroyBlockPos(block);
		game.ffmltest$setDestroyingItem(new ItemStack(ItemProbe.STICKY.get()));
		boolean kept = game.ffmltest$sameDestroyTarget(block);
		game.ffmltest$setDestroyingItem(new ItemStack(Items.DEBUG_STICK));
		boolean reset = !game.ffmltest$sameDestroyTarget(block);
		game.ffmltest$setDestroyBlockPos(position);
		game.ffmltest$setDestroyingItem(item);
		return kept && reset ? null
				: "after a change of the held stack the item that asks to go on " + (kept ? "does" : "does not")
						+ " and another " + (reset ? "does not" : "does");
	}

	/** The creative screen prepares the searches when it is made; it is not shown. */
	private static @Nullable String search(Minecraft minecraft, Level level) {
		SessionSearchTrees.Key key = CreativeModeTabSearchRegistry.getNameSearchKey(ItemProbe.SEARCHED.get());
		if (key == null) {
			return "the mod's tab has no search bar";
		}
		AbstractContainerMenu menu = minecraft.player.containerMenu;
		new CreativeModeInventoryScreen(minecraft.player, level.enabledFeatures(), false);
		minecraft.player.containerMenu = menu;
		List<ItemStack> found = minecraft.getConnection().searchTrees().creativeNameSearch(key).search("sticky");
		return found.stream().anyMatch(stack -> stack.is(ItemProbe.STICKY.get())) ? null : "the search of the mod's tab found " + found;
	}

	/** A picture of 16 by 16 at a place of the screen. */
	record PipState(int x0, int y0) implements PictureInPictureRenderState {
		@Override
		public int x1() {
			return x0 + 16;
		}

		@Override
		public int y1() {
			return y0 + 16;
		}

		@Override
		public float scale() {
			return 1;
		}

		@Override
		public @Nullable ScreenRectangle scissorArea() {
			return null;
		}

		@Override
		public @Nullable ScreenRectangle bounds() {
			return PictureInPictureRenderState.getBounds(x0, y0, x1(), y1(), null);
		}
	}

	/** A quiet sound of the game's, heard everywhere, that notes being asked for its stream. */
	private static final class Probe extends AbstractSoundInstance {
		private volatile boolean asked;

		private Probe(String sound) {
			super(Identifier.withDefaultNamespace(sound), SoundSource.MASTER, RandomSource.create(1));
			volume = 0.05F;
			relative = true;
			attenuation = SoundInstance.Attenuation.NONE;
		}

		/** The run's master volume is zero. */
		@Override
		public boolean canStartSilent() {
			return true;
		}

		@Override
		public CompletableFuture<AudioStream> getStream(SoundBufferLibrary soundBuffers, Sound stream, boolean looping) {
			asked = true;
			return soundBuffers.getStream(stream.getPath(), looping);
		}
	}
}
