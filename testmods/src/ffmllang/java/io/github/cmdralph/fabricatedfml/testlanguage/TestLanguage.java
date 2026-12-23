package io.github.cmdralph.fabricatedfml.testlanguage;

import java.lang.annotation.ElementType;
import java.util.List;

import net.neoforged.fml.ModContainer;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.language.IModLanguageLoader;
import net.neoforged.neoforgespi.language.ModFileScanData;

/**
 * A mod language of its own: a mod is the one class its jar marks with {@link Entry}. It finds that class as the
 * platform's own loader does, through the module layer it is given, which Fabric Loader doesn't have.
 */
public final class TestLanguage implements IModLanguageLoader {
	@Override
	public String name() {
		return "ffmllang";
	}

	@Override
	public String version() {
		return "1";
	}

	@Override
	public ModContainer loadMod(IModInfo info, ModFileScanData scan, ModuleLayer layer) {
		List<String> entries = scan.getAnnotatedBy(Entry.class, ElementType.TYPE)
				.filter(found -> info.getModId().equals(found.annotationData().get("value")))
				.map(found -> found.clazz().getClassName()).toList();
		if (entries.size() != 1) throw new IllegalStateException(info.getModId() + " has " + entries.size() + " entry classes, not one");
		Module module = layer.findModule(info.getOwningFile().getFile().getId()).orElseThrow();
		Class<?> entry = Class.forName(module, entries.get(0));
		if (entry == null) throw new IllegalStateException("There is no class " + entries.get(0));
		return new TestContainer(info, entry);
	}
}
