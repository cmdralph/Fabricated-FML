package io.github.cmdralph.fabricatedfml.every;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads every class of the game and has Java verify it, without running any. With all hooks on, that shows whether each of
 * them and each mixin fits; a class that is broken otherwise ends the game when something first uses it.
 */
@Mod(EveryClass.ID)
public final class EveryClass {
	public static final String ID = "ffmlevery";
	private static final Logger LOGGER = LoggerFactory.getLogger(ID);
	private static final int MAX_NAMED = 100;

	public EveryClass(FMLJavaModLoadingContext context) {
		context.getModEventBus().addListener(EventPriority.NORMAL, false, FMLLoadCompleteEvent.class, event -> check());
	}

	private static void check() {
		Map<String, String> broken = new TreeMap<>();
		int loaded = 0;
		try {
			for (String name : names()) {
				try {
					// Listing its methods links a class, which verifies it, and doesn't initialise it.
					Class.forName(name, false, Level.class.getClassLoader()).getDeclaredMethods();
					loaded++;
				} catch (ClassNotFoundException | LinkageError | RuntimeException e) {
					broken.put(name, String.valueOf(e).lines().limit(2).reduce("", (all, line) -> all + " " + line.strip()));
				}
			}
		} catch (IOException | URISyntaxException e) {
			LOGGER.error("[{}] FAIL the game's jar can't be read", ID, e);
			return;
		}
		broken.entrySet().stream().limit(MAX_NAMED).forEach(one -> LOGGER.error("[{}] FAIL {}:{}", ID, one.getKey(), one.getValue()));
		LOGGER.info("[{}] DONE {} classes loaded, {} broken", ID, loaded, broken.size());
	}

	/** The classes of the jar that the game's are loaded from, which on Forge is several joined into one. */
	private static List<String> names() throws IOException, URISyntaxException {
		URL location = Level.class.getProtectionDomain().getCodeSource().getLocation();
		return location.getProtocol().equals("file") ? GameClasses.inJar(Path.of(location.toURI())) : GameClasses.ofTheGamesModFile();
	}
}
