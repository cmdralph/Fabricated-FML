package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/** The mod's mob is drawn by the mod's renderer, with its model's layers and a layer added to the renderer later. */
final class LayersCheck {
	private static final ModelLayerLocation BODY = new ModelLayerLocation(FfmlTest.id("walker"), "main");
	private static final int WALKER = -4202; // an id the server gives no entity
	private static final int WAIT_TICKS = 100;
	private static int layerDrawn;
	private static @Nullable Walker walker;

	private static final class Drawing extends MobRenderer<Walker, HumanoidModel<Walker>> {
		private Drawing(EntityRendererProvider.Context context) {
			super(context, new HumanoidModel<>(context.bakeLayer(BODY)), 0.5F);
		}

		@Override
		public ResourceLocation getTextureLocation(Walker entity) {
			return ResourceLocation.withDefaultNamespace("textures/entity/zombie/zombie.png");
		}
	}

	/** Counts the frames it is drawn in. */
	private static final class Added extends RenderLayer<Walker, HumanoidModel<Walker>> {
		private Added(Drawing renderer) {
			super(renderer);
		}

		@Override
		public void render(PoseStack poseStack, MultiBufferSource buffers, int light, Walker entity, float limbSwing,
				float limbSwingAmount, float partialTick, float age, float headYaw, float headPitch) {
			if (entity == walker) layerDrawn++;
		}
	}

	private LayersCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, EntityRenderersEvent.RegisterLayerDefinitions.class,
				event -> event.registerLayerDefinition(BODY,
						() -> LayerDefinition.create(HumanoidModel.createMesh(CubeDeformation.NONE, 0), 64, 64)));
		modBus.addListener(EventPriority.NORMAL, false, EntityRenderersEvent.RegisterRenderers.class,
				event -> event.registerEntityRenderer(Walker.TYPE.get(), Drawing::new));
		modBus.addListener(EventPriority.NORMAL, false, EntityRenderersEvent.AddLayers.class, event -> {
			EntityRenderer<Walker> renderer = event.getEntityRenderer(Walker.TYPE.get());
			if (renderer instanceof Drawing drawing) drawing.addLayer(new Added(drawing));
		});
		ClientChecks.step("layers", LayersCheck::show);
	}

	private static boolean show(Minecraft minecraft, ClientLevel level, int tick) {
		if (tick == 0) {
			walker = Walker.TYPE.get().create(level);
			Vec3 place = minecraft.player.getEyePosition().add(minecraft.player.getLookAngle().scale(3));
			walker.setPos(place.x, place.y - 1, place.z);
			level.putNonPlayerEntity(WALKER, walker);
			return false;
		}
		if (layerDrawn == 0 && tick < WAIT_TICKS) return false;
		Checks.run("layers", level, () -> {
			if (!(minecraft.getEntityRenderDispatcher().getRenderer(walker) instanceof Drawing)) {
				return "the mod's mob is drawn by " + minecraft.getEntityRenderDispatcher().getRenderer(walker);
			}
			return layerDrawn > 0 ? null : "the layer added to the mob's renderer was never drawn";
		});
		level.removeEntity(WALKER, Entity.RemovalReason.DISCARDED);
		walker = null;
		return true;
	}
}
