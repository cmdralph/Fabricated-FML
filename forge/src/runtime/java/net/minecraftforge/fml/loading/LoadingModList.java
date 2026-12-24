/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from the class of the same name in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.fml.loading;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import net.minecraftforge.fml.loading.moddiscovery.BackgroundScanHandler;
import net.minecraftforge.fml.loading.moddiscovery.ModFile;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import net.minecraftforge.fml.loading.moddiscovery.ModInfo;
import net.minecraftforge.forgespi.locating.IModFile;

/**
 * The mods of this launch as FML sorts them. The first who asks for the list has it made, which may be a mixin plugin.
 * Forge's coremods and access transformers aren't added here: the mods were translated before the game started.
 */
public class LoadingModList {
	private static LoadingModList instance;

	private final List<ModFileInfo> modFiles;
	private final List<ModInfo> sortedList;
	private final Map<String, ModFileInfo> fileById;
	private final List<EarlyLoadingException> preLoadErrors = new ArrayList<>();
	private List<IModFile> brokenFiles = new ArrayList<>();

	private LoadingModList(List<ModFile> files, List<ModInfo> sorted) {
		modFiles = files.stream().map(ModFile::getModFileInfo).map(ModFileInfo.class::cast).collect(Collectors.toList());
		sortedList = new ArrayList<>(sorted);
		fileById = modFiles.stream().map(ModFileInfo::getMods).flatMap(Collection::stream).map(ModInfo.class::cast)
				.collect(Collectors.toMap(ModInfo::getModId, ModInfo::getOwningFile));
	}

	public static LoadingModList of(List<ModFile> modFiles, List<ModInfo> sortedList, EarlyLoadingException earlyLoadingException) {
		instance = new LoadingModList(modFiles, sortedList);
		if (earlyLoadingException != null) instance.preLoadErrors.add(earlyLoadingException);
		return instance;
	}

	public static LoadingModList get() {
		FMLLoader.start();
		return instance;
	}

	public void addForScanning(BackgroundScanHandler backgroundScanHandler) {
		backgroundScanHandler.setLoadingModList(this);
		modFiles.stream().map(ModFileInfo::getFile).forEach(backgroundScanHandler::submitForScanning);
	}

	public List<ModFileInfo> getModFiles() {
		return modFiles;
	}

	public Path findResource(String className) {
		for (ModFileInfo file : modFiles) {
			Path resource = file.getFile().findResource(className);
			if (Files.exists(resource)) return resource;
		}
		return null;
	}

	/** Forge answers with addresses that only its own loader can open; these open anywhere. */
	public Enumeration<URL> findAllURLsForResource(String name) {
		String resourceName = name.startsWith("/") ? name.substring(1) : name;
		List<URL> found = new ArrayList<>();
		for (ModFileInfo file : modFiles) {
			Path resource = file.getFile().findResource(resourceName);
			if (!Files.exists(resource)) continue;
			try {
				found.add(resource.toUri().toURL());
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		return Collections.enumeration(found);
	}

	public ModFileInfo getModFileById(String modid) {
		return fileById.get(modid);
	}

	public List<ModInfo> getMods() {
		return sortedList;
	}

	public List<EarlyLoadingException> getErrors() {
		return preLoadErrors;
	}

	public void setBrokenFiles(List<IModFile> brokenFiles) {
		this.brokenFiles = brokenFiles;
	}

	public List<IModFile> getBrokenFiles() {
		return brokenFiles;
	}
}
