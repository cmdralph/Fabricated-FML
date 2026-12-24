package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/**
 * What a mod sees and changes while the world is drawn: the stages in their order, the fog, the camera and the field of
 * view, and the outline of the block the player looks at.
 */
public final class ViewCheck {
	private static final List<Stage> STAGES = List.of(Stage.AFTER_SKY, Stage.AFTER_SOLID_BLOCKS,
			Stage.AFTER_CUTOUT_MIPPED_BLOCKS_BLOCKS, Stage.AFTER_CUTOUT_BLOCKS, Stage.AFTER_ENTITIES,
			Stage.AFTER_BLOCK_ENTITIES, Stage.AFTER_TRANSLUCENT_BLOCKS, Stage.AFTER_TRIPWIRE_BLOCKS,
			Stage.AFTER_PARTICLES, Stage.AFTER_WEATHER, Stage.AFTER_LEVEL);
	private static final float YAW = 33;
	private static final double FIELD = 40;

	/** What the game drew the terrain with in a frame in which the mod changed fog and view. */
	private record Seen(float fogStart, float fogEnd, float[] fogColor, float yaw, float zoom) {
	}

	private static final List<Stage> FRAME = new ArrayList<>();
	private static List<Stage> last = List.of();
	private static boolean changing;
	private static @Nullable Seen seen;
	private static int framesAtStart;

	private static boolean hiding;
	private static int asked;
	private static int phaseStart; // the tick of the step at which it last looked anew
	private static int drawn;
	private static float pitch;
	private static ClientChecks.@Nullable Placed floor;
	private static @Nullable String outlineProblem;

	private ViewCheck() {
	}

	/** Told by a mixin of each outline the game draws. */
	public static void outlined() {
		drawn++;
	}

	static void register() {
		listen();
		ClientChecks.atEnd("renderlevel",
				() -> last.equals(STAGES) ? null : "the stages of a frame came as " + last + ", not " + STAGES);
		ClientChecks.step("fog", ViewCheck::fog);
		ClientChecks.step("outline", ViewCheck::outline);
	}

	private static void listen() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.class, event -> {
			if (event.getStage() == Stage.AFTER_SKY) FRAME.clear();
			FRAME.add(event.getStage());
			if (event.getStage() == Stage.AFTER_LEVEL) last = List.copyOf(FRAME);
			if (changing && event.getStage() == Stage.AFTER_SOLID_BLOCKS) {
				seen = new Seen(RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(),
						RenderSystem.getShaderFogColor().clone(), event.getCamera().getYRot(),
						event.getProjectionMatrix().m11());
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ViewportEvent.RenderFog.class, event -> {
			if (changing && event.getMode() == FogRenderer.FogMode.FOG_TERRAIN) {
				event.setNearPlaneDistance(3);
				event.setFarPlaneDistance(17);
				event.setCanceled(true); // or the game keeps its own distances
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ViewportEvent.ComputeFogColor.class, event -> {
			if (changing) {
				event.setRed(0.25F);
				event.setGreen(0.5F);
				event.setBlue(0.75F);
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ViewportEvent.ComputeCameraAngles.class, event -> {
			if (changing) event.setYaw(YAW);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ViewportEvent.ComputeFov.class, event -> {
			if (changing && event.usedConfiguredFov()) event.setFOV(FIELD);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderHighlightEvent.Block.class, event -> {
			if (Minecraft.getInstance().hitResult instanceof BlockHitResult hit
					&& event.getTarget().getBlockPos().equals(hit.getBlockPos())) {
				asked++;
				if (hiding) event.setCanceled(true);
			}
		});
	}

	private static boolean fog(Minecraft minecraft, ClientLevel level, int tick) {
		if (tick == 0) {
			changing = true;
			seen = null;
			framesAtStart = ClientChecks.frames();
			return false;
		}
		if (ClientChecks.frames() - framesAtStart < 2 || seen == null && tick < 100) return false;
		changing = false;
		Checks.run("fog", level, ViewCheck::judgeFog);
		return true;
	}

	private static @Nullable String judgeFog() {
		if (seen == null) return "no stage of a frame came while the mod changed the view";
		if (seen.fogStart() != 3 || seen.fogEnd() != 17) {
			return "the terrain's fog went from " + seen.fogStart() + " to " + seen.fogEnd() + ", not from 3 to 17";
		}
		float[] color = seen.fogColor();
		if (Math.abs(color[0] - 0.25F) > 0.01F || Math.abs(color[1] - 0.5F) > 0.01F || Math.abs(color[2] - 0.75F) > 0.01F) {
			return "the fog's color was " + Arrays.toString(color);
		}
		if (seen.yaw() != YAW) return "the camera looked to " + seen.yaw() + ", not " + YAW;
		double zoom = 1 / Math.tan(Math.toRadians(FIELD / 2));
		return Math.abs(seen.zoom() - zoom) < 0.15 ? null
				: "the projection scales by " + seen.zoom() + ", not " + zoom + " as the field of view asks";
	}

	/** Looks down at the floor: first the game draws the outline, then the mod cancels it. */
	private static boolean outline(Minecraft minecraft, ClientLevel level, int tick) {
		if (tick == 0) {
			pitch = minecraft.player.getXRot();
			minecraft.player.setXRot(90);
			minecraft.player.xRotO = 90;
			BlockPos below = minecraft.player.blockPosition().below();
			if (level.getBlockState(below).isAir()) {
				floor = ClientChecks.Placed.place(level, below, Blocks.STONE.defaultBlockState());
			}
			lookAnew(false, tick);
			return false;
		}
		if (ClientChecks.frames() - framesAtStart < 2 && tick - phaseStart < 80) return false;
		if (!hiding) {
			outlineProblem = asked > 0 && drawn > 0 ? null
					: "looking at a block, the mod was asked " + asked + " times and the game drew " + drawn + " outlines";
			lookAnew(true, tick);
			return false;
		}
		String problem = outlineProblem != null ? outlineProblem : asked > 0 && drawn == 0 ? null
				: "with its outline cancelled, the mod was asked " + asked + " times and the game drew " + drawn;
		hiding = false;
		minecraft.player.setXRot(pitch);
		minecraft.player.xRotO = pitch;
		if (floor != null) floor.undo();
		Checks.report("outline", level, problem);
		return true;
	}

	private static void lookAnew(boolean hide, int tick) {
		hiding = hide;
		phaseStart = tick;
		asked = 0;
		drawn = 0;
		framesAtStart = ClientChecks.frames();
	}
}
