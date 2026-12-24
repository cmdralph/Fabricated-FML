package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/**
 * What a mod does to the game's baked models: it has one more baked that no block or item names, puts one of its own in
 * the place of a block's, and is told when all are baked.
 */
final class BakingCheck {
	private static final ResourceLocation ALONE = FfmlTest.id("standalone/alone");

	/** What the mod puts in the place of its block's model. */
	private static final class Changed extends BakedModelWrapper<BakedModel> {
		private Changed(BakedModel model) {
			super(model);
		}
	}

	private static boolean told;

	private BakingCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, ModelEvent.RegisterAdditional.class, event -> event.register(ALONE));
		modBus.addListener(EventPriority.NORMAL, false, ModelEvent.ModifyBakingResult.class, event -> {
			ModelResourceLocation probe = BlockModelShaper.stateToModelLocation(FfmlTest.PROBE.get().defaultBlockState());
			event.getModels().computeIfPresent(probe, (name, model) -> new Changed(model));
		});
		modBus.addListener(EventPriority.NORMAL, false, ModelEvent.BakingCompleted.class, event -> {
			ModelResourceLocation probe = BlockModelShaper.stateToModelLocation(FfmlTest.PROBE.get().defaultBlockState());
			told = event.getModels().get(probe) instanceof Changed && event.getModelManager() != null
					&& event.getModelBakery() != null;
		});
		ClientChecks.once("baking", (minecraft, level) -> {
			BakedModel used = minecraft.getBlockRenderer().getBlockModel(FfmlTest.PROBE.get().defaultBlockState());
			if (!(used instanceof Changed)) return "the game draws the block with " + used + ", not the mod's change";
			return told ? null : "the mod was not told, after its change, that the models are baked";
		});
		ClientChecks.once("standalone", (minecraft, level) -> standalone(minecraft));
	}

	private static @Nullable String standalone(Minecraft minecraft) {
		if (minecraft.getModelManager().getModelBakery() == null) return "the model manager has no bakery";
		BakedModel model = minecraft.getModelManager().getModel(ALONE);
		if (model == minecraft.getModelManager().getMissingModel()) return "the model that the mod had baked is missing";
		var quads = model.getQuads(null, Direction.UP, RandomSource.create(1), ModelData.EMPTY, null);
		ResourceLocation wanted = FfmlTest.id("block/probe");
		return !quads.isEmpty() && quads.get(0).getSprite().contents().name().equals(wanted) ? null
				: "the model that the mod had baked has " + quads.size() + " faces on top, not one with " + wanted;
	}
}
