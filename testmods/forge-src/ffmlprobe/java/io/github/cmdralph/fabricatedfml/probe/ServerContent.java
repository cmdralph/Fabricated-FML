package io.github.cmdralph.fabricatedfml.probe;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ConfigTracker;
import net.minecraftforge.fml.config.IConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

/** What the mods have added to a server's data, commands and configs: nothing here changes the world. */
final class ServerContent {
	private final MinecraftServer server;
	private final Findings findings;

	ServerContent(MinecraftServer server, Findings findings) {
		this.server = server;
		this.findings = findings;
	}

	void list(@Nullable CommandDispatcher<CommandSourceStack> commands) {
		findings.guard("registries", () -> new RegistryContent(server, findings).list());
		findings.guard("recipes", this::recipes);
		findings.guard("advancements", this::advancements);
		findings.guard("capabilities", () -> findings.list("capabilities", Answers.registered()));
		findings.guard("creative tabs", this::creativeTabs);
		findings.guard("commands", () -> commands(commands));
		findings.guard("configs", this::configs);
	}

	private void recipes() {
		Map<String, List<String>> byType = new TreeMap<>();
		for (Recipe<?> recipe : server.getRecipeManager().getRecipes()) {
			ResourceLocation id = recipe.getId();
			if (Findings.wanted(id)) {
				String type = String.valueOf(ForgeRegistries.RECIPE_TYPES.getKey(recipe.getType()));
				byType.computeIfAbsent(type, key -> new ArrayList<>()).add(id.toString());
			}
		}
		byType.values().forEach(Collections::sort);
		findings.section("recipes").putAll(byType);
	}

	private void advancements() {
		findings.list("advancements", server.getAdvancements().getAllAdvancements().stream().map(advancement -> advancement.getId())
				.filter(Findings::wanted).map(ResourceLocation::toString).collect(Collectors.toList()));
	}

	/** A mod's tabs with all they show, and of the game's tabs what mods have put into them. */
	private void creativeTabs() {
		CreativeModeTabs.tryRebuildTabContents(server.getWorldData().enabledFeatures(), true, server.registryAccess());
		for (CreativeModeTab tab : CreativeModeTabs.allTabs()) {
			// The others are the search, the hotbar and the inventory.
			if (tab.getType() != CreativeModeTab.Type.CATEGORY) {
				continue;
			}
			ResourceLocation id = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab);
			Map<String, Integer> counts = new TreeMap<>();
			for (ItemStack stack : tab.getDisplayItems()) {
				ResourceLocation item = ForgeRegistries.ITEMS.getKey(stack.getItem());
				if (Findings.wanted(id) || Findings.wanted(item)) {
					counts.merge(item + data(stack), 1, Integer::sum);
				}
			}
			if (Findings.wanted(id) || !counts.isEmpty()) {
				findings.section("creative_tabs").put(String.valueOf(id), counts);
			}
		}
	}

	/** What tells a stack from others of its item, when only lists are compared. */
	private String data(ItemStack stack) {
		CompoundTag tag = stack.getTag();
		if (!FfmlProbe.LISTS_ONLY || tag == null || tag.isEmpty()) {
			return "";
		}
		String[] text = new String[1];
		String error = findings.attempt(() -> text[0] = canonical(tag));
		return " " + (error != null ? error : findings.plain(text[0]));
	}

	/** NBT with its names and lists in order: some mods keep a list in a map that has another order in each run. */
	private static String canonical(Tag tag) {
		if (tag instanceof CompoundTag compound) {
			return compound.getAllKeys().stream().sorted().map(key -> key + ":" + canonical(compound.get(key)))
					.collect(Collectors.joining(",", "{", "}"));
		}
		if (tag instanceof ListTag list) {
			return list.stream().map(ServerContent::canonical).sorted().collect(Collectors.joining(",", "[", "]"));
		}
		return tag.getAsString();
	}

	/** The names a command can start with. */
	private void commands(@Nullable CommandDispatcher<CommandSourceStack> commands) {
		if (commands == null) {
			throw new IllegalStateException("RegisterCommandsEvent never came");
		}
		findings.list("commands", commands.getRoot().getChildren().stream().map(CommandNode::getName).collect(Collectors.toList()));
	}

	/** Those a server has loaded with their values; the client's are only named. */
	private void configs() {
		for (ModConfig config : new TreeMap<>(ConfigTracker.INSTANCE.fileMap()).values()) {
			if (!Findings.wanted(config.getModId())) {
				continue;
			}
			findings.guard("config " + config.getFileName(), () -> {
				Map<String, String> values = new TreeMap<>();
				IConfigSpec<?> spec = config.getSpec();
				if (spec instanceof ForgeConfigSpec own && own.isLoaded()) {
					values(values, "", own.getValues());
				}
				findings.section("configs").put(config.getFileName(), values);
			});
		}
	}

	private void values(Map<String, String> into, String path, UnmodifiableConfig config) {
		for (UnmodifiableConfig.Entry entry : config.entrySet()) {
			String name = path + entry.getKey();
			Object value = entry.getRawValue();
			if (value instanceof ForgeConfigSpec.ConfigValue<?> set) {
				String[] text = new String[1];
				String error = findings.attempt(() -> text[0] = String.valueOf(set.get()));
				// In full: a list may come in another order at each launch, and what is cut off can't be put in order.
				into.put(name, error != null ? error : findings.plain(text[0]));
			} else if (value instanceof UnmodifiableConfig nested) {
				values(into, name + ".", nested);
			}
		}
	}
}
