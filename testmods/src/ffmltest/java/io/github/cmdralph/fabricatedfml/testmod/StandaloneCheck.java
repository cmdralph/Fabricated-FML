package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.standalone.SimpleUnbakedStandaloneModel;
import net.neoforged.neoforge.client.model.standalone.StandaloneModelKey;

/** A model that no block or item names, which NeoForge loads and bakes because a mod asks for it. */
public final class StandaloneCheck {
	private static final Identifier MODEL = Identifier.fromNamespaceAndPath(FfmlTest.ID, "standalone/alone");
	private static final StandaloneModelKey<QuadCollection> KEY = new StandaloneModelKey<>(MODEL::toString);

	private StandaloneCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(ModelEvent.RegisterStandalone.class,
				event -> event.register(KEY, SimpleUnbakedStandaloneModel.quadCollection(MODEL)));
	}

	/** A cube has six faces; the missing model would too, so the sprite of its faces has to be stone's. */
	public static void check(Level level) {
		ModelManager models = Minecraft.getInstance().getModelManager();
		QuadCollection baked = models.getStandaloneModel(KEY);
		String problem = null;
		if (baked == null) {
			problem = "getStandaloneModel has no model for the key that was registered";
		} else if (baked.getAll().size() != 6 || !baked.getAll().getFirst().materialInfo().sprite().contents().name()
				.equals(Identifier.withDefaultNamespace("block/stone"))) {
			problem = "the standalone model has " + baked.getAll().size() + " quads, not those of a stone cube";
		} else if (models.getModelBakery() == null) {
			problem = "getModelBakery has nothing after a reload";
		}
		Checks.report("standalone", level, problem);
	}
}
