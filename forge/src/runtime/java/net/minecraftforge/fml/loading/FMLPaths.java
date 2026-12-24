/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from the class of the same name in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.fml.loading;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import cpw.mods.modlauncher.api.IEnvironment;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;

/**
 * FML's folders. A mod's mixin plugin may ask for them before anything of the game has run, so they fill themselves, and
 * FML's settings are read with them.
 */
public enum FMLPaths {
	GAMEDIR(),
	MODSDIR("mods"),
	CONFIGDIR("config"),
	FMLCONFIG(false, CONFIGDIR, "fml.toml");

	static {
		loadAbsolutePaths(LaunchState.get().gameDir());
		FMLConfig.load();
		getOrCreateGameRelativePath(Paths.get(FMLConfig.defaultConfigPath()));
	}

	private final Path relativePath;
	private final boolean isDirectory;
	private Path absolutePath;

	FMLPaths() {
		this("");
	}

	FMLPaths(String... path) {
		relativePath = computePath(path);
		isDirectory = true;
	}

	FMLPaths(boolean isDir, FMLPaths parent, String... path) {
		relativePath = parent.relativePath.resolve(computePath(path));
		isDirectory = isDir;
	}

	private static Path computePath(String... path) {
		return Paths.get(path[0], Arrays.copyOfRange(path, 1, path.length));
	}

	public static void setup(IEnvironment environment) {
		loadAbsolutePaths(environment.getProperty(IEnvironment.Keys.GAMEDIR.get()).orElseThrow(() -> new RuntimeException("No game path found")));
	}

	public static void loadAbsolutePaths(Path rootPath) {
		for (FMLPaths path : values()) {
			path.absolutePath = rootPath.resolve(path.relativePath).toAbsolutePath().normalize();
			if (path.isDirectory) create(path.absolutePath);
		}
	}

	public static Path getOrCreateGameRelativePath(Path path) {
		Path folder = GAMEDIR.get().resolve(path);
		create(folder);
		return folder;
	}

	private static void create(Path folder) {
		if (Files.isDirectory(folder)) return;
		try {
			Files.createDirectories(folder);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	public Path relative() {
		return relativePath;
	}

	public Path get() {
		return absolutePath;
	}
}
