package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import org.jetbrains.annotations.Nullable;

/** An item that draws itself and changes how the arm holds it, and a helmet with a model of its own. */
final class ItemRendererCheck {
	private static final int LIGHT = 0xF000F0;
	private static int itemDrawn;
	private static int helmDrawn;

	private ItemRendererCheck() {
	}

	/** Counts the items it is asked to draw. */
	private static final class Counting extends BlockEntityWithoutLevelRenderer {
		private Counting(Minecraft minecraft) {
			super(minecraft.getBlockEntityRenderDispatcher(), minecraft.getEntityModels());
		}

		@Override
		public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poseStack,
				MultiBufferSource buffers, int light, int overlay) {
			itemDrawn++;
		}
	}

	static IClientItemExtensions gadget() {
		return new IClientItemExtensions() {
			private @Nullable BlockEntityWithoutLevelRenderer renderer;

			@Override
			public BlockEntityWithoutLevelRenderer getCustomRenderer() {
				if (renderer == null) renderer = new Counting(Minecraft.getInstance());
				return renderer;
			}

			@Override
			public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
				return HumanoidModel.ArmPose.CROSSBOW_HOLD;
			}
		};
	}

	static IClientItemExtensions helm() {
		return new IClientItemExtensions() {
			private @Nullable HumanoidModel<?> model;

			@Override
			public HumanoidModel<?> getHumanoidArmorModel(LivingEntity entity, ItemStack stack, EquipmentSlot slot,
					HumanoidModel<?> original) {
				if (model == null) model = counting();
				return model;
			}
		};
	}

	private static HumanoidModel<LivingEntity> counting() {
		return new HumanoidModel<>(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)) {
			@Override
			public void renderToBuffer(PoseStack poseStack, VertexConsumer consumer, int light, int overlay, float red,
					float green, float blue, float alpha) {
				helmDrawn++;
			}
		};
	}

	static void register() {
		ClientChecks.once("itemrenderer", ItemRendererCheck::draw);
	}

	/** Draws the item as an inventory does, and the player who holds it and wears the helmet as the world does. */
	private static @Nullable String draw(Minecraft minecraft, ClientLevel level) {
		LocalPlayer player = minecraft.player;
		MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
		itemDrawn = 0;
		helmDrawn = 0;
		minecraft.getItemRenderer().renderStatic(new ItemStack(Content.GADGET.get()), ItemDisplayContext.GUI, LIGHT,
				OverlayTexture.NO_OVERLAY, new PoseStack(), buffers, level, 0);
		buffers.endBatch();
		if (itemDrawn == 0) return "the item's own renderer was never asked to draw it";
		int selected = player.getInventory().selected;
		ItemStack held = player.getInventory().getItem(selected);
		ItemStack worn = player.getItemBySlot(EquipmentSlot.HEAD);
		try {
			player.getInventory().setItem(selected, new ItemStack(Content.GADGET.get()));
			player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Content.HELM.get()));
			PlayerRenderer renderer = (PlayerRenderer) minecraft.getEntityRenderDispatcher()
					.<LocalPlayer>getRenderer(player);
			renderer.render(player, 0, 1, new PoseStack(), buffers, LIGHT);
			buffers.endBatch();
			HumanoidModel.ArmPose pose = player.getMainArm() == HumanoidArm.RIGHT
					? renderer.getModel().rightArmPose : renderer.getModel().leftArmPose;
			if (pose != HumanoidModel.ArmPose.CROSSBOW_HOLD) return "the arm that holds the item has the pose " + pose;
			return helmDrawn > 0 ? null : "the helmet's own model was never drawn";
		} finally {
			player.getInventory().setItem(selected, held);
			player.setItemSlot(EquipmentSlot.HEAD, worn);
		}
	}
}
