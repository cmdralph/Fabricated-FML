package io.github.cmdralph.fabricatedfml.inlanguage;

import io.github.cmdralph.fabricatedfml.testlanguage.Entry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Written in the test language, which is what makes it: an item it registers shows that it ran. */
@Entry(InLanguage.ID)
public final class InLanguage {
	public static final String ID = "ffmlin_lang";
	private static final Logger LOGGER = LoggerFactory.getLogger(ID);

	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);
	private static final RegistryObject<Item> TOKEN = ITEMS.register("token", () -> new Item(new Item.Properties()));

	public InLanguage(IEventBus modBus) {
		ITEMS.register(modBus);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, this::started);
	}

	private void started(ServerStartedEvent event) {
		boolean own = ModList.get().getModContainerById(ID).map(ModContainer::getMod).orElse(null) == this;
		report("constructed", own ? null : "the mod list doesn't have the container its language made");
		String item = String.valueOf(ForgeRegistries.ITEMS.getKey(TOKEN.get()));
		report("item", item.equals(ID + ":token") ? null : "its item is registered as " + item);
		report("library-mixin",
				System.getProperty("ffmllang.mixin") == null ? null : "a mixin of its language's jar is in the game, which Forge doesn't show Mixin");
		TagKey<Item> replaced = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("ffmlplain", "replaced"));
		boolean last = new ItemStack(Items.BOWL).is(replaced) && !new ItemStack(Items.STICK).is(replaced);
		report("resources", last ? null : "a file of the mod it depends on replaced its own");
		LOGGER.info("[{}] DONE", ID);
	}

	private static void report(String check, String problem) {
		if (problem == null) {
			LOGGER.info("[{}] PASS {}", ID, check);
		} else {
			LOGGER.error("[{}] FAIL {}: {}", ID, check, problem);
		}
	}
}
