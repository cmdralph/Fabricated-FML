package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.model.block.CustomUnbakedBlockStateModel;
import net.neoforged.neoforge.client.registries.NeoForgeClientRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Kinds of block models have a registry from 26.4 on. */
final class ModelKinds {
	private ModelKinds() {
	}

	static void register(IEventBus modBus, String name, MapCodec<? extends CustomUnbakedBlockStateModel> codec) {
		modBus.addListener(RegisterEvent.class, event -> event.register(NeoForgeClientRegistries.Keys.BLOCK_STATE_MODEL_TYPE,
				Identifier.fromNamespaceAndPath(FfmlTest.ID, name), () -> codec));
	}
}
