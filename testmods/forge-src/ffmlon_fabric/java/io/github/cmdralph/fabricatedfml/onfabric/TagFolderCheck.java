package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * A registry of a Fabric mod's own, made by Fabric API, whose tags lie where the game looks for them. Forge looks in a folder
 * that begins with the registry's namespace. Fabric API is named by reflection, as the test mods are built without it.
 */
final class TagFolderCheck {
	private static final ResourceKey<Registry<String>> SPELLS =
			ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("ffmlspells", "spell"));
	private static final String SPARK = "spark";

	private static @Nullable Registry<String> spells;

	private TagFolderCheck() {
	}

	/** While the mod is made, as a Fabric mod's initializer would. */
	static void register() {
		spells = create();
		Registry.register(spells, ResourceLocation.fromNamespaceAndPath("ffmlspells", SPARK), SPARK);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> started());
	}

	@SuppressWarnings("unchecked") // Reflection doesn't keep what the registry holds.
	private static Registry<String> create() {
		try {
			Class<?> builder = Class.forName("net.fabricmc.fabric.api.event.registry.FabricRegistryBuilder");
			for (Method method : builder.getMethods()) {
				if (method.getName().equals("createSimple") && method.getParameterCount() == 1
						&& method.getParameterTypes()[0].isInstance(SPELLS)) {
					Object made = method.invoke(null, SPELLS);
					return (Registry<String>) builder.getMethod("buildAndRegister").invoke(made);
				}
			}
			throw new IllegalStateException("FabricRegistryBuilder makes no registry from a key");
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Fabric API's registry builder can't be used", e);
		}
	}

	/**
	 * A Fabric mod's initializer may ask for a client tag of its own registry, and it runs before Forge has a list of its
	 * mods. No Forge mod can run then, so the list is put aside for one question.
	 */
	private static @Nullable String early() {
		try {
			Field list = ModList.class.getDeclaredField("INSTANCE");
			list.setAccessible(true);
			Object kept = list.get(null);
			list.set(null, null);
			try {
				String folder = TagManager.getTagDir(SPELLS);
				return "tags/spell".equals(folder) ? null : "before Forge's mod list, the registry's tags are read from " + folder;
			} catch (RuntimeException e) {
				return "before Forge's mod list, asking for the folder of the registry's tags ends with " + e;
			} finally {
				list.set(null, kept);
			}
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void started() {
		OnFabric.report("early-tagfolder", early());
		TagKey<String> known = TagKey.create(SPELLS, ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "known"));
		boolean found = false;
		for (Holder<String> each : spells.getTagOrEmpty(known)) {
			found |= SPARK.equals(each.value());
		}
		OnFabric.report("tagfolder", found ? null : "the tag in data/ffmlon_fabric/tags/spell doesn't hold its entry");
	}
}
