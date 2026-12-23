package io.github.cmdralph.fabricatedfml.neoforge.mixin.tags;

import java.util.List;
import java.util.stream.Stream;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.tags.TagEntry;
import net.minecraft.tags.TagFile;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fabric API and NeoForge both add {@code remove()}, for the keys {@code fabric:remove} and {@code remove}. Fabric API's
 * replaces NeoForge's and is what its tag loader asks, so it answers with both lists. After Fabric API's mixin, which has the
 * usual priority.
 */
@Mixin(value = TagFile.class, priority = 1100)
abstract class TagFileMixin {
	@Shadow
	@Final
	private List<TagEntry> remove;

	@ModifyReturnValue(method = "remove", at = @At("RETURN"))
	private List<TagEntry> ffml$both(List<TagEntry> fabrics) {
		// As on NeoForge, an entry to be removed doesn't have to exist.
		Stream<TagEntry> own = remove.stream()
				.map(entry -> entry.isTag() ? TagEntry.optionalTag(entry.getId()) : TagEntry.optionalElement(entry.getId()));
		return remove.isEmpty() ? fabrics : Stream.concat(fabrics.stream(), own).toList();
	}
}
