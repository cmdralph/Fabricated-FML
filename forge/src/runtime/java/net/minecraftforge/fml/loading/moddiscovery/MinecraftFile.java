/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from MinecraftLocator in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.fml.loading.moddiscovery;

import java.util.List;

import com.electronwill.nightconfig.core.Config;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;

/** The game's own entry in FML's list. Its classes are not scanned: there is no annotation of FML's in them. */
public final class MinecraftFile {
	private MinecraftFile() {
	}

	public static ModFile create(LaunchState state) {
		Config mod = Config.inMemory();
		mod.set("modId", LaunchState.GAME);
		mod.set("version", state.minecraft());
		mod.set("displayName", "Minecraft");
		mod.set("logoFile", "mcplogo.png");
		mod.set("credits", "Mojang, deobfuscated by MCP");
		mod.set("authors", "MCP: Searge,ProfMobius,IngisKahn,Fesh0r,ZeuX,R4wk,LexManos,Bspkrs");
		mod.set("description", "Minecraft, decompiled and deobfuscated with MCP technology");
		return ClasslessFile.create(state, LaunchState.GAME, "minecraft", "Mojang Studios, All Rights Reserved", List.of(mod));
	}
}
