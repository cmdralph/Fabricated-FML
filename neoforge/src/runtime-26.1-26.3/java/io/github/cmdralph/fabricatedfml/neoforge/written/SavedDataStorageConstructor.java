package io.github.cmdralph.fabricatedfml.neoforge.written;

import java.nio.file.Path;

import com.mojang.datafixers.DataFixer;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.SavedDataStorage;

abstract class SavedDataStorageConstructor extends SavedDataStorage {
	public SavedDataStorageConstructor(ServerLevel level, Path folder, DataFixer fixer, HolderLookup.Provider registries) {
		super(folder, fixer, registries);
		this.level = level;
	}
}
