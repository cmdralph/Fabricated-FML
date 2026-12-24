package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LootTable.class)
public interface LootTableAccess {
	/** The game's array, which {@link LootTableMixin} keeps the same as Forge's list. */
	@Accessor("pools")
	LootPool[] ffml$pools();
}
