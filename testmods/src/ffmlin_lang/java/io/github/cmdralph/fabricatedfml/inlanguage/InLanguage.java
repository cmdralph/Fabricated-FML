package io.github.cmdralph.fabricatedfml.inlanguage;

import io.github.cmdralph.fabricatedfml.testlanguage.Entry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Written in the test language, which is what makes it: an item it registers shows that it ran. */
@Entry(InLanguage.ID)
public final class InLanguage {
	public static final String ID = "ffmlin_lang";
	private static final Logger LOGGER = LoggerFactory.getLogger(ID);

	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
	private static final DeferredItem<Item> TOKEN = ITEMS.registerSimpleItem("token");

	public InLanguage(IEventBus modBus) {
		ITEMS.register(modBus);
		NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> {
			boolean own = ModList.get().getModContainerById(ID).map(ModContainer::getEventBus).orElse(null) == modBus;
			report("constructed", own ? null : "the mod list doesn't have the container its language made");
			String item = String.valueOf(BuiltInRegistries.ITEM.getKey(TOKEN.get()));
			report("item", item.equals(ID + ":token") ? null : "its item is registered as " + item);
			report("library-mixin", System.getProperty("ffmllang.mixin") != null ? null : "the mixin of the library with its language isn't in the game");
			LOGGER.info("[{}] DONE", ID);
		});
	}

	private static void report(String check, String problem) {
		if (problem == null) LOGGER.info("[{}] PASS {}", ID, check);
		else LOGGER.error("[{}] FAIL {}: {}", ID, check, problem);
	}
}
