package io.github.cmdralph.fabricatedfml.bridge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPlan;

/**
 * What the runtime library is handed to Fabric Loader with for the mods of this launch.
 *
 * @param jars     the library's own and, beside it, the mixins through which it adds to enums what the mods add
 * @param enumPlan what it adds to them, for {@link LaunchState}: never a file on the class path, where a mod could put one
 */
record RuntimeLibrary(List<Path> jars, String enumPlan) {
	/** @param entries of all mods that are loaded */
	static RuntimeLibrary of(Path runtime, Collection<EnumEntry> entries, TranslationCache cache) throws IOException {
		EnumPlan plan = EnumPlan.of(entries);
		return new RuntimeLibrary(plan.mixins() == null ? List.of(runtime) : List.of(runtime, cache.storeNested(plan.mixins())), plan.text());
	}
}
