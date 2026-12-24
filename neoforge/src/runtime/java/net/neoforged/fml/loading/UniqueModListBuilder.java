package net.neoforged.fml.loading;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import net.neoforged.fml.loading.moddiscovery.ModFile;

/**
 * Stands in for FML's, which takes one file of each mod and mixes them all by a hash map on the way. Fabricated-FML has
 * done both, and a second time gives another order: the installed Fabric mods are in the list now.
 */
public class UniqueModListBuilder {
	private final List<ModFile> files;

	public UniqueModListBuilder(List<ModFile> files) {
		this.files = List.copyOf(files);
	}

	public UniqueModListData buildUniqueList() {
		return new UniqueModListData(files, List.of(), files.stream().collect(Collectors.groupingBy(file -> file.getModInfos().get(0).getModId())));
	}

	public record UniqueModListData(List<ModFile> modFiles, List<ModFile> discardedFiles, Map<String, List<ModFile>> modFilesByFirstId) {
	}
}
