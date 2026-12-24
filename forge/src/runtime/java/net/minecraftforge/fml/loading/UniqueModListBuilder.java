/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from the class of the same name in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.fml.loading;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toList;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraftforge.fml.loading.moddiscovery.ModFile;

/**
 * Fabricated-FML has chosen one jar for each mod, so there is nothing to choose here. Forge's mixes the files up in a hash
 * map, while their order decides where mods stand that no dependency puts in place.
 */
public class UniqueModListBuilder {
	private final List<ModFile> modFiles;

	public UniqueModListBuilder(List<ModFile> modFiles) {
		this.modFiles = modFiles;
	}

	public UniqueModListData buildUniqueList() {
		return new UniqueModListData(modFiles,
				modFiles.stream().collect(groupingBy(file -> file.getModInfos().get(0).getModId(), LinkedHashMap::new, toList())));
	}

	public record UniqueModListData(List<ModFile> modFiles, Map<String, List<ModFile>> modFilesByFirstId) {
	}
}
