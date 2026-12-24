package io.github.cmdralph.fabricatedfml.forge.mixin.sound;

import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.concurrent.CompletableFuture;

/** The method Forge adds to sounds, by which one makes its own audio stream. */
@Mixin(SoundInstance.class)
public interface SoundInstanceInvoker {
	@Invoker(value = "getStream", remap = false)
	CompletableFuture<AudioStream> ffml$getStream(SoundBufferLibrary library, Sound sound, boolean looping);
}
