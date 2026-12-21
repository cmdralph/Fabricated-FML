package io.github.cmdralph.fabricatedfml.bridge;

import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.LanguageAdapterException;
import net.fabricmc.loader.api.ModContainer;

/**
 * Where Fabricated-FML starts. Fabric Loader creates language adapters once its mods are resolved and on the class
 * path, and before it reads entrypoints, class tweakers and mixin configs: the first moment our code runs, and the last
 * at which mods can still be added. It adapts no language.
 */
public final class EntryAdapter implements LanguageAdapter {
	public EntryAdapter() throws Exception {
		new Launch(new LoaderBridge()).run();
	}

	@Override
	public <T> T create(ModContainer mod, String value, Class<T> type) throws LanguageAdapterException {
		throw new LanguageAdapterException("fabricated-fml is no language");
	}
}
