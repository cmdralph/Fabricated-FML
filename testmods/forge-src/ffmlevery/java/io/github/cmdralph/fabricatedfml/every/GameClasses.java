package io.github.cmdralph.fabricatedfml.every;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.locating.IModFile;

/** The names of the game's classes, from either kind of place it can be in. */
final class GameClasses {
	private static final String END = ".class";
	/** Where Mojang's classes are in the game; what else is in a jar of it came with a platform. */
	private static final String[] PACKAGES = {"com/mojang", "net/minecraft"};

	private GameClasses() {
	}

	/** Every class of one jar. */
	static List<String> inJar(Path jar) throws IOException {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			return names(zip.stream().map(ZipEntry::getName).filter(name -> !name.startsWith("META-INF/")));
		}
	}

	/** The classes that Forge's mod list has under "minecraft": its parts can be read only through that. */
	static List<String> ofTheGamesModFile() throws IOException {
		IModFile game = ModList.get().getModFileById("minecraft").getFile();
		List<String> files = new ArrayList<>();
		for (String folder : PACKAGES) {
			Path root = game.findResource(folder.split("/"));
			try (Stream<Path> found = Files.walk(root)) {
				found.filter(Files::isRegularFile)
						.forEach(file -> files.add(folder + "/" + root.relativize(file).toString()));
			}
		}
		return names(files.stream());
	}

	private static List<String> names(Stream<String> files) {
		return files.filter(file -> file.endsWith(END))
				.map(file -> file.substring(0, file.length() - END.length()).replace('/', '.')).sorted().toList();
	}
}
