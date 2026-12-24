/*
 * Copyright (c) NeoForged and contributors
 * Adapted from the class of the same name in FancyModLoader (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.neoforged.fml.loading;

import net.neoforged.fml.FMLVersion;
import net.neoforged.neoforgespi.language.IModLanguageLoader;

/** FML's looks its version up in the jar it comes from, which is not FML's own here. */
public abstract class BuiltInLanguageLoader implements IModLanguageLoader {
	@Override
	public String version() {
		return FMLVersion.getVersion();
	}
}
