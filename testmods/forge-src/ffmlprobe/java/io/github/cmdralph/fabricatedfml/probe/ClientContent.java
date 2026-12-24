package io.github.cmdralph.fabricatedfml.probe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.IForgeRegistry;

/**
 * What the mods have added to a client. What the game keeps to itself is read as Forge mods read it, by SRG's name, which
 * the platform has to understand.
 */
final class ClientContent {
	private final Minecraft minecraft;
	private final Findings findings;

	ClientContent(Minecraft minecraft, Findings findings) {
		this.minecraft = minecraft;
		this.findings = findings;
	}

	void list() {
		findings.guard("key mappings", this::keyMappings);
		findings.guard("menu screens", this::menuScreens);
		findings.guard("entity renderers", this::entityRenderers);
		findings.guard("block entity renderers", this::blockEntityRenderers);
		findings.guard("particle providers", this::particleProviders);
		findings.guard("reload listeners", this::reloadListeners);
		findings.guard("translations", () -> Translations.list(findings));
		new ClientModels(minecraft, findings).list();
	}

	/** All of them: the game's are the same everywhere, and a mod's need not be named after it. */
	private void keyMappings() {
		for (KeyMapping mapping : minecraft.options.keyMappings) {
			findings.section("key_mappings").put(mapping.getName(), mapping.getCategory());
		}
	}

	static <T> List<ResourceLocation> mods(IForgeRegistry<T> registry) {
		return registry.getKeys().stream().filter(Findings::wanted).sorted().toList();
	}

	static <T> Object hidden(Class<T> owner, String srgName, T instance) throws IllegalAccessException {
		return ObfuscationReflectionHelper.findField(owner, srgName).get(instance);
	}

	private void menuScreens() throws IllegalAccessException {
		Map<?, ?> screens = (Map<?, ?>) hidden(MenuScreens.class, "f_96196_", null);
		findings.list("menu_screens", mods(ForgeRegistries.MENU_TYPES).stream()
				.filter(id -> screens.containsKey(ForgeRegistries.MENU_TYPES.getValue(id))).map(ResourceLocation::toString).toList());
	}

	private void entityRenderers() {
		for (ResourceLocation id : mods(ForgeRegistries.ENTITY_TYPES)) {
			Object renderer = minecraft.getEntityRenderDispatcher().renderers.get(ForgeRegistries.ENTITY_TYPES.getValue(id));
			if (renderer != null) {
				findings.section("entity_renderers").put(id.toString(), findings.clean(renderer.getClass().getName()));
			}
		}
	}

	private void blockEntityRenderers() throws IllegalAccessException {
		Map<?, ?> renderers = (Map<?, ?>) hidden(BlockEntityRenderDispatcher.class, "f_112251_",
				minecraft.getBlockEntityRenderDispatcher());
		for (ResourceLocation id : mods(ForgeRegistries.BLOCK_ENTITY_TYPES)) {
			Object renderer = renderers.get(ForgeRegistries.BLOCK_ENTITY_TYPES.getValue(id));
			if (renderer != null) {
				findings.section("block_entity_renderers").put(id.toString(), findings.clean(renderer.getClass().getName()));
			}
		}
	}

	private void particleProviders() throws IllegalAccessException {
		Map<?, ?> providers = (Map<?, ?>) hidden(ParticleEngine.class, "f_107293_", minecraft.particleEngine);
		findings.list("particle_providers", mods(ForgeRegistries.PARTICLE_TYPES).stream().filter(providers::containsKey)
				.map(ResourceLocation::toString).toList());
	}

	private void reloadListeners() throws IllegalAccessException {
		Collection<?> listeners = (Collection<?>) hidden(ReloadableResourceManager.class, "f_203816_",
				(ReloadableResourceManager) minecraft.getResourceManager());
		ReloadListeners.write(findings, new ArrayList<>(listeners));
	}
}
