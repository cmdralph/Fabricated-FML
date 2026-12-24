package io.github.cmdralph.fabricatedfml.probe;

import com.mojang.brigadier.CommandDispatcher;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforgespi.language.IModInfo;
import org.jspecify.annotations.Nullable;

/**
 * Writes into the game folder's probe.json what the other mods add to the game and what of it works, then logs "PROBE
 * done". The same jar runs on NeoForge and on us, and ci/corpus_run.py compares the two files.
 *
 * <p>This part looks at a dedicated server, a few ticks after it has started. A client is {@link ProbeClient}'s. With
 * {@code -Dffml.probe.list=true} it tries nothing, and lists what there is with more about each thing.
 *
 * <p>It also logs which kind of mod container it was given, which is the mod language that loaded it, and the order the
 * mods are in.
 */
@Mod(FfmlProbe.ID)
public final class FfmlProbe {
	public static final String ID = "ffmlprobe";
	/** For a whole pack of mods, each of which was tried by itself. */
	static final boolean LISTS_ONLY = Boolean.getBoolean("ffml.probe.list");

	/** Before the first look: what mods put off to their first ticks is done by then. */
	private static final int SETTLE_TICKS = 20;

	private @Nullable ServerProbe probe;
	/** The server's commands, as the event that fills them has them: the one way to them on every version. */
	private @Nullable CommandDispatcher<CommandSourceStack> commands;

	public FfmlProbe(ModContainer container) {
		Findings.LOGGER.info("PROBE container {}", container.getClass().getName());
		Findings.LOGGER.info("PROBE order: {}", ModList.get().getMods().stream().map(IModInfo::getModId).collect(Collectors.joining(" ")));
		NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> commands = event.getDispatcher());
		NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, this::started);
		NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, this::tick);
	}

	private void started(ServerStartedEvent event) {
		MinecraftServer server = event.getServer();
		if (server.isDedicatedServer()) {
			probe = new ServerProbe(server, commands, SETTLE_TICKS);
		}
	}

	private void tick(ServerTickEvent.Post event) {
		if (probe != null && probe.tick()) {
			probe = null;
		}
	}
}
