package io.github.cmdralph.fabricatedfml.testmod.mixin;

import java.util.List;

import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game's own field of this name has another type. */
@Mixin(WeightedList.Builder.class)
public interface WeightedListBuilderAccess<E> {
	@Accessor("result")
	List<Weighted<E>> ffmltest$result();
}
