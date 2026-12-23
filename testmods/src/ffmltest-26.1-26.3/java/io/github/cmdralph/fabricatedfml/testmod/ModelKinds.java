package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterBlockStateModels;
import net.neoforged.neoforge.client.model.block.CustomUnbakedBlockStateModel;

/** Kinds of block models have an event of their own up to 26.3. */
final class ModelKinds {
	private ModelKinds() {
	}

	static void register(IEventBus modBus, String name, MapCodec<? extends CustomUnbakedBlockStateModel> codec) {
		modBus.addListener(RegisterBlockStateModels.class, event -> event.registerModel(Identifier.fromNamespaceAndPath(FfmlTest.ID, name), codec));
	}
}
