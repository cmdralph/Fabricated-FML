package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Supplier;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.serialization.Codec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Saved data that is made and read with the level it belongs to. */
@Mixin(value = SavedDataType.class, priority = 500)
abstract class SavedDataTypeMixin<T extends SavedData> {
	public SavedDataType.Factory<T> factory;
	public SavedDataType.Factory<Codec<T>> codecFactory;

	@Inject(method = "<init>(Lnet/minecraft/resources/Identifier;Ljava/util/function/Supplier;Lcom/mojang/serialization/Codec;Lnet/minecraft/util/datafix/DataFixTypes;)V",
			at = @At("TAIL"))
	private void ffml$anyLevel(Identifier id, Supplier<T> constructor, Codec<T> codec, DataFixTypes fix, CallbackInfo info) {
		factory = level -> constructor.get();
		codecFactory = level -> codec;
	}

	public SavedDataType.Factory<T> factory() {
		return factory;
	}

	public SavedDataType.Factory<Codec<T>> codecFactory() {
		return codecFactory;
	}

	/** The game's own values are missing in a type made with factories. */
	@ModifyReturnValue(method = "constructor", at = @At("RETURN"))
	private Supplier<T> ffml$constructor(Supplier<T> vanilla) {
		return vanilla != null ? vanilla : () -> factory.create(null);
	}

	@ModifyReturnValue(method = "codec", at = @At("RETURN"))
	private Codec<T> ffml$codec(Codec<T> vanilla) {
		return vanilla != null ? vanilla : codecFactory.create(null);
	}
}
