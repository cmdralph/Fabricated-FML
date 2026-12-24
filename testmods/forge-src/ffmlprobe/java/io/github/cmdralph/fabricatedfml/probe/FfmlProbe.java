package io.github.cmdralph.fabricatedfml.probe;

import com.mojang.brigadier.CommandDispatcher;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.forgespi.language.IModInfo;
import org.jetbrains.annotations.Nullable;

/**
 * Writes into the game folder's probe.json what the other mods add to the game and what of it works, then logs "PROBE
 * done". The same jar runs on Forge and on us, and ci/corpus_run.py compares the two files.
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

	private final ReloadListeners listeners = new ReloadListeners();
	private @Nullable ServerProbe probe;
	/** The server's commands, as the event that fills them has them. */
	private @Nullable CommandDispatcher<CommandSourceStack> commands;

	/** No parameter, so that another mod language, which has no context of javafml's to give, can construct it too. */
	public FfmlProbe() {
		Findings.LOGGER.info("PROBE container {}",
				ModList.get().getModContainerById(ID).map(container -> container.getClass().getName()).orElse("none"));
		Findings.LOGGER.info("PROBE order: {}", ModList.get().getMods().stream().map(IModInfo::getModId).collect(Collectors.joining(" ")));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RegisterCommandsEvent.class,
				event -> commands = event.getDispatcher());
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, this::started);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ServerTickEvent.class, this::tick);
		listeners.watchServer();
		// A class of its own, which a dedicated server never loads.
		if (FMLEnvironment.dist == Dist.CLIENT) {
			ProbeClient.start();
		}
	}

	private void started(ServerStartedEvent event) {
		MinecraftServer server = event.getServer();
		if (server.isDedicatedServer()) {
			probe = new ServerProbe(server, commands, listeners, SETTLE_TICKS);
		}
	}

	private void tick(TickEvent.ServerTickEvent event) {
		if (event.phase == TickEvent.Phase.END && probe != null && probe.tick()) {
			probe = null;
		}
	}
}
