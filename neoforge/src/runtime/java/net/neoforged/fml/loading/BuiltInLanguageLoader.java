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
