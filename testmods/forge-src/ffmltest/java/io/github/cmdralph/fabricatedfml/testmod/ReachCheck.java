package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.common.ForgeMod;
import org.jetbrains.annotations.Nullable;

/**
 * Forge's reach attributes change what the player points at: a block straight above, and an entity there, each just out
 * of reach until the player reaches further.
 */
final class ReachCheck {
	private static final UUID FURTHER = UUID.fromString("9f0e1b4a-2f55-4a6f-9d43-6f0d1f6a5c11");
	private static final int STAND = -4201; // an id the server gives no entity

	private ReachCheck() {
	}

	static void register() {
		ClientChecks.once("reach", ReachCheck::reach);
	}

	/** Looks straight up, past a column of air that the check makes, at what it puts there. */
	private static @Nullable String reach(Minecraft minecraft, ClientLevel level) {
		LocalPlayer player = minecraft.player;
		float pitch = player.getXRot();
		BlockPos eyes = BlockPos.containing(player.getEyePosition());
		List<ClientChecks.Placed> placed = new ArrayList<>();
		try {
			player.setXRot(-90);
			player.xRotO = -90;
			for (int y = 1; y <= 12; y++) {
				placed.add(ClientChecks.Placed.place(level, eyes.above(y), Blocks.AIR.defaultBlockState()));
			}
			String problem = block(minecraft, level, eyes);
			return problem != null ? problem : entity(minecraft, level);
		} finally {
			placed.forEach(ClientChecks.Placed::undo);
			player.setXRot(pitch);
			player.xRotO = pitch;
			minecraft.gameRenderer.pick(1.0F);
		}
	}

	private static @Nullable String block(Minecraft minecraft, ClientLevel level, BlockPos eyes) {
		LocalPlayer player = minecraft.player;
		BlockPos pos = eyes.above(Mth.ceil(player.getBlockReach()) + 1);
		var placed = ClientChecks.Placed.place(level, pos, Blocks.STONE.defaultBlockState());
		try {
			minecraft.gameRenderer.pick(1.0F);
			boolean before = pointsAt(minecraft, pos);
			boolean after = further(player, ForgeMod.BLOCK_REACH.get(), () -> {
				minecraft.gameRenderer.pick(1.0F);
				return pointsAt(minecraft, pos);
			});
			return !before && after ? null : "a block out of reach was " + (before ? "" : "not ") + "pointed at, and "
					+ (after ? "" : "not ") + "with a longer reach";
		} finally {
			placed.undo();
		}
	}

	private static boolean pointsAt(Minecraft minecraft, BlockPos pos) {
		return minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == BlockHitResult.Type.BLOCK
				&& hit.getBlockPos().equals(pos);
	}

	private static @Nullable String entity(Minecraft minecraft, ClientLevel level) {
		LocalPlayer player = minecraft.player;
		ArmorStand stand = new ArmorStand(level, player.getX(), player.getEyeY() + player.getEntityReach() + 1,
				player.getZ());
		stand.setNoGravity(true);
		level.putNonPlayerEntity(STAND, stand);
		try {
			minecraft.gameRenderer.pick(1.0F);
			boolean before = pointsAt(minecraft, stand);
			boolean after = further(player, ForgeMod.ENTITY_REACH.get(), () -> {
				minecraft.gameRenderer.pick(1.0F);
				return pointsAt(minecraft, stand);
			});
			return !before && after ? null : "an entity out of reach was " + (before ? "" : "not ") + "pointed at, and "
					+ (after ? "" : "not ") + "with a longer reach";
		} finally {
			level.removeEntity(STAND, Entity.RemovalReason.DISCARDED);
		}
	}

	private static boolean pointsAt(Minecraft minecraft, Entity entity) {
		return minecraft.hitResult instanceof EntityHitResult hit && hit.getEntity() == entity;
	}

	/** What is so while the player reaches three blocks further. */
	private static boolean further(LocalPlayer player, Attribute reach, BooleanSupplier looks) {
		AttributeInstance attribute = player.getAttribute(reach);
		attribute.addTransientModifier(new AttributeModifier(FURTHER, "ffmltest", 3, AttributeModifier.Operation.ADDITION));
		try {
			return looks.getAsBoolean();
		} finally {
			attribute.removeModifier(FURTHER);
		}
	}
}
