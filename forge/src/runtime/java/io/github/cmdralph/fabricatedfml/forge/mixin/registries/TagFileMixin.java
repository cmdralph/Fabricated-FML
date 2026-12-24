package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.List;

import com.mojang.serialization.Codec;
import io.github.cmdralph.fabricatedfml.forge.TagRemovals;
import net.minecraft.tags.TagEntry;
import net.minecraft.tags.TagFile;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applied after Fabric API's mixin, whose codec and whose {@code remove} list these are. */
@Mixin(value = TagFile.class, priority = 1100)
abstract class TagFileMixin {
	@Shadow
	@Final
	@Mutable
	public static Codec<TagFile> CODEC;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$readRemove(CallbackInfo callback) {
		CODEC = TagRemovals.reading(CODEC);
	}

	/** The constructor that Forge adds, with which its data generators write the list. */
	@Inject(method = "<init>(Ljava/util/List;ZLjava/util/List;)V", at = @At("TAIL"))
	private void ffml$removals(List<TagEntry> entries, boolean replace, List<TagEntry> removed, CallbackInfo callback) {
		TagRemovals.add((TagFile) (Object) this, removed);
	}
}
