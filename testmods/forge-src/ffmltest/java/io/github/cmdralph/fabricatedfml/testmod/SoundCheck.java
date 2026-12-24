package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.client.event.sound.PlaySoundSourceEvent;
import net.minecraftforge.client.event.sound.PlayStreamingSourceEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** A sound the mod takes away, one it puts another in the place of, and one that brings its own stream. */
final class SoundCheck {
	private static final int WAIT_TICKS = 100;

	/** A sound of the game's at volume zero, heard everywhere, that notes being asked for its stream. */
	private static final class Probe extends AbstractSoundInstance {
		private volatile boolean asked;

		private Probe(String sound) {
			super(ResourceLocation.withDefaultNamespace(sound), SoundSource.MASTER, RandomSource.create(1));
			volume = 0;
			relative = true;
			attenuation = SoundInstance.Attenuation.NONE;
		}

		@Override
		public boolean canStartSilent() {
			return true;
		}

		@Override
		public CompletableFuture<AudioStream> getStream(SoundBufferLibrary soundBuffers, Sound sound, boolean looping) {
			asked = true;
			return soundBuffers.getStream(sound.getPath(), looping);
		}
	}

	private static final Probe SILENCED = new Probe("ui.button.click");
	private static final Probe REPLACED = new Probe("ui.button.click");
	private static final Probe SUBSTITUTE = new Probe("ui.button.click");
	private static final Probe STREAM = new Probe("music_disc.cat");
	/** Filled by the sound thread. */
	private static final Set<SoundInstance> STARTED = ConcurrentHashMap.newKeySet();
	private static final Set<SoundInstance> STREAMED = ConcurrentHashMap.newKeySet();

	private SoundCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlaySoundEvent.class, event -> {
			if (event.getSound() == SILENCED) event.setSound(null);
			else if (event.getSound() == REPLACED) event.setSound(SUBSTITUTE);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlaySoundSourceEvent.class,
				event -> STARTED.add(event.getSound()));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayStreamingSourceEvent.class,
				event -> STREAMED.add(event.getSound()));
		ClientChecks.step("sound", (minecraft, level, tick) -> {
			if (tick == 0) {
				play(minecraft);
				return false;
			}
			if (tick < WAIT_TICKS && !(STARTED.contains(SUBSTITUTE) && STREAMED.contains(STREAM))) return false;
			minecraft.getSoundManager().stop(SUBSTITUTE);
			minecraft.getSoundManager().stop(STREAM);
			minecraft.getSoundManager().updateSourceVolume(SoundSource.MASTER,
					minecraft.options.getSoundSourceVolume(SoundSource.MASTER));
			Checks.run("sound", level, SoundCheck::judge);
			return true;
		});
	}

	private static void play(Minecraft minecraft) {
		// The game plays nothing while the master volume is zero, as in a test run: too low to hear is enough.
		minecraft.getSoundManager().updateSourceVolume(SoundSource.MASTER, 0.0001F);
		minecraft.getSoundManager().play(SILENCED);
		minecraft.getSoundManager().play(REPLACED);
		minecraft.getSoundManager().play(STREAM);
	}

	private static @Nullable String judge() {
		if (STARTED.contains(SILENCED)) return "a sound that was taken away was played";
		if (!STARTED.contains(SUBSTITUTE) || STARTED.contains(REPLACED)) {
			return "of a sound and the one put in its place, " + (STARTED.contains(REPLACED) ? "the first" : "neither")
					+ " started";
		}
		if (!STREAM.asked || !STREAMED.contains(STREAM)) {
			return "the sound with a stream of its own was " + (STREAM.asked ? "" : "not ") + "asked for it and "
					+ (STREAMED.contains(STREAM) ? "" : "not ") + "told of its channel";
		}
		return null;
	}
}
