package io.github.cmdralph.fabricatedfml.testmod;

import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.entity.animation.json.AnimationLoader;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterBlockModelsEvent;
import org.jspecify.annotations.Nullable;

/**
 * NeoForge's events on baking models, and the entity animations from data files that models can ask for while they
 * are baked: assets/ffmltest/neoforge/animations/entity/probe.json.
 */
public final class ModelCheck {
	private static final Identifier ADDED = id("added_by_event");

	private static ModelBakery.@Nullable BakingResult modified;
	private static @Nullable ItemModel added;
	private static ModelBakery.@Nullable BakingResult completed;
	private static @Nullable ModelBakery bakery;
	private static boolean bakerySawAnimation;
	private static boolean blockSawAnimation;

	private ModelCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(ModelEvent.ModifyBakingResult.class, event -> {
			modified = event.getBakingResult();
			added = modified.itemStackModels().get(id("token"));
			modified.itemStackModels().put(ADDED, added);
			bakerySawAnimation = animationOf(event.getModelBakery());
		});
		modBus.addListener(ModelEvent.BakingCompleted.class, event -> {
			completed = event.getBakingResult();
			bakery = event.getModelBakery();
		});
		// The game draws the barrier's block model only in a minecart, a display or a hand.
		modBus.addListener(RegisterBlockModelsEvent.class, event -> event.register((BlockModel.Unbaked) (context, transformation) -> {
			blockSawAnimation = context.pendingAnimations().get(id("probe")) != null;
			return context.missingBlockModel();
		}, Blocks.BARRIER));
	}

	public static void check(Level level) {
		String problem = null;
		if (modified == null || added == null) {
			problem = "ModifyBakingResult was not posted with the baked models";
		} else if (completed == null || completed.itemStackModels().get(ADDED) != added) {
			problem = "BakingCompleted was not posted with the model added to the baking result";
		} else if (bakery == null) {
			problem = "BakingCompleted has no model bakery";
		} else if (Minecraft.getInstance().getModelManager().getItemModel(ADDED) != added) {
			problem = "the model added to the baking result is not the one the game uses";
		}
		Checks.report("baking", level, problem);
		Checks.report("animation", level, bakerySawAnimation && blockSawAnimation ? null
				: "an animation from a data file was there for the models' bakery: " + bakerySawAnimation + ", for a block model: "
						+ blockSawAnimation);
	}

	/** The bakery hands its animations to item models, through a field that nothing public reads. */
	private static boolean animationOf(ModelBakery models) {
		try {
			Field field = ModelBakery.class.getDeclaredField("pendingAnimations");
			field.setAccessible(true);
			return ((AnimationLoader.PendingAnimations) field.get(models)).get(id("probe")) != null;
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(FfmlTest.ID, path);
	}
}
