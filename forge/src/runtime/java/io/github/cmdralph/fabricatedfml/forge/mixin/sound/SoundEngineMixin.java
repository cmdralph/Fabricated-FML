package io.github.cmdralph.fabricatedfml.forge.mixin.sound;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.sound.PlaySoundSourceEvent;
import net.minecraftforge.client.event.sound.PlayStreamingSourceEvent;
import net.minecraftforge.common.MinecraftForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Forge's sound events: a mod can replace or silence a sound before it is played, and hears of the channel a sound started
 * on. A sound of a mod may also make its own audio stream.
 */
@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
	@Unique
	private static final String PLAY = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V";

	/** Whether a kind of sound makes its own stream, looked up once for each class. */
	@Unique
	private static final ClassValue<Boolean> ffml$ownStream = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			try {
				return type.getMethod("getStream", SoundBufferLibrary.class, Sound.class, boolean.class).getDeclaringClass() != SoundInstance.class;
			} catch (NoSuchMethodException e) {
				throw new IllegalStateException(type + " is a sound without Forge's method", e);
			}
		}
	};

	@Shadow
	private boolean loaded;

	@WrapMethod(method = PLAY)
	private void ffml$soundEvent(SoundInstance instance, Operation<Void> original) {
		if (!loaded) {
			original.call(instance);
			return;
		}
		SoundInstance played = ForgeHooksClient.playSound((SoundEngine) (Object) this, instance);
		if (played != null) original.call(played);
	}

	/** A sound that doesn't make its own stream is left to the game's call, where Fabric API asks it its own way. */
	@WrapOperation(method = PLAY, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/sounds/SoundBufferLibrary;getStream(Lnet/minecraft/resources/ResourceLocation;Z)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<AudioStream> ffml$modStream(SoundBufferLibrary library, ResourceLocation path, boolean looping,
			Operation<CompletableFuture<AudioStream>> original, @Local(argsOnly = true) SoundInstance instance, @Local Sound sound) {
		if (ffml$ownStream.get(instance.getClass())) return ((SoundInstanceInvoker) instance).ffml$getStream(library, sound, looping);
		return original.call(library, path, looping);
	}

	// The game hands the channel its sound in the consumer; the event follows it on the same thread.
	@WrapOperation(method = PLAY, at = @At(value = "INVOKE",
			target = "Ljava/util/concurrent/CompletableFuture;thenAccept(Ljava/util/function/Consumer;)Ljava/util/concurrent/CompletableFuture;", ordinal = 0))
	private CompletableFuture<Void> ffml$soundStarted(CompletableFuture<SoundBuffer> buffer, Consumer<SoundBuffer> start,
			Operation<CompletableFuture<Void>> original, @Local(argsOnly = true) SoundInstance instance, @Local ChannelAccess.ChannelHandle handle) {
		SoundEngine engine = (SoundEngine) (Object) this;
		return original.call(buffer, start.andThen(loaded -> handle.execute(
				channel -> MinecraftForge.EVENT_BUS.post(new PlaySoundSourceEvent(engine, instance, channel)))));
	}

	@WrapOperation(method = PLAY, at = @At(value = "INVOKE",
			target = "Ljava/util/concurrent/CompletableFuture;thenAccept(Ljava/util/function/Consumer;)Ljava/util/concurrent/CompletableFuture;", ordinal = 1))
	private CompletableFuture<Void> ffml$streamStarted(CompletableFuture<AudioStream> stream, Consumer<AudioStream> start,
			Operation<CompletableFuture<Void>> original, @Local(argsOnly = true) SoundInstance instance, @Local ChannelAccess.ChannelHandle handle) {
		SoundEngine engine = (SoundEngine) (Object) this;
		return original.call(stream, start.andThen(opened -> handle.execute(
				channel -> MinecraftForge.EVENT_BUS.post(new PlayStreamingSourceEvent(engine, instance, channel)))));
	}
}
