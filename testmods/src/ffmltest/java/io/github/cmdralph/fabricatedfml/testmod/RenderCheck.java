package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.CustomBlockOutlineRenderer;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jspecify.annotations.Nullable;

/**
 * NeoForge's events on drawing the world. Each check calls the game's own method that draws the thing, so that it does
 * not depend on what the player happens to look at; the methods are private and differ between versions.
 */
public final class RenderCheck {
	private enum Outline { LEAVE, REPLACE, HIDE }

	private static Outline outline = Outline.LEAVE;
	private static int outlineEvents;
	private static boolean outlineDrawn;

	private RenderCheck() {
	}

	static void register() {
		NeoForge.EVENT_BUS.addListener(ExtractBlockOutlineRenderStateEvent.class, RenderCheck::outline);
	}

	public static void check(Level level) {
		report("outline", level, () -> outlineOf(level));
	}

	private static void outline(ExtractBlockOutlineRenderStateEvent event) {
		if (outline == Outline.LEAVE) {
			return;
		}
		outlineEvents++;
		if (outline == Outline.HIDE) {
			event.setCanceled(true);
		} else {
			// A proxy, since what render takes differs between versions.
			event.addCustomRenderer((CustomBlockOutlineRenderer) Proxy.newProxyInstance(RenderCheck.class.getClassLoader(),
					new Class<?>[] {CustomBlockOutlineRenderer.class}, (proxy, method, arguments) -> switch (method.getName()) {
						case "render" -> outlineDrawn = true;
						case "hashCode" -> System.identityHashCode(proxy);
						case "equals" -> proxy == arguments[0];
						default -> "the check's outline renderer";
					}));
		}
	}

	/** A mod's outline renderer reaches the render state and is what draws it; a cancelled outline leaves none. */
	private static @Nullable String outlineOf(Level level) throws ReflectiveOperationException {
		Minecraft minecraft = Minecraft.getInstance();
		BlockPos pos = ground(level);
		HitResult looked = minecraft.hitResult;
		Object camera = field(minecraft.gameRenderer, "mainCamera");
		Object extractor = declaring(minecraft.levelRenderer, "extractBlockOutline") != null ? minecraft.levelRenderer
				: field(minecraft, "levelExtractor");
		Method extract = declaring(extractor, "extractBlockOutline");
		LevelRenderState replaced = new LevelRenderState();
		LevelRenderState hidden = new LevelRenderState();
		minecraft.hitResult = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
		try {
			outlineEvents = 0;
			outline = Outline.REPLACE;
			extract.invoke(extractor, camera, replaced);
			outline = Outline.HIDE;
			extract.invoke(extractor, camera, hidden);
		} finally {
			outline = Outline.LEAVE;
			minecraft.hitResult = looked;
		}
		BlockOutlineRenderState state = replaced.blockOutlineRenderState;
		if (outlineEvents != 2) {
			return "the outline of " + level.getBlockState(pos) + " was asked about " + outlineEvents + " times, not twice";
		} else if (state == null || state.customRenderers().size() != 1) {
			return "the outline's render state is " + state + " and not one with the renderer that was added";
		} else if (hidden.blockOutlineRenderState != null) {
			return "a cancelled outline still has the render state " + hidden.blockOutlineRenderState;
		}
		Method draw = declaring(minecraft.levelRenderer, "submitBlockOutline");
		if (draw == null) {
			draw = declaring(minecraft.levelRenderer, "renderBlockOutline");
		}
		// The renderer says it drew the outline, so nothing else that the method takes is used.
		Object[] arguments = new Object[draw.getParameterCount()];
		for (int i = 0; i < arguments.length; i++) {
			Class<?> type = draw.getParameterTypes()[i];
			arguments[i] = type == LevelRenderState.class ? replaced : type == boolean.class ? Boolean.FALSE
					: type == PoseStack.class ? new PoseStack() : null;
		}
		draw.invoke(minecraft.levelRenderer, arguments);
		return outlineDrawn ? null : "the custom outline renderer was not asked to draw";
	}

	/** The first block under the player that is not air. */
	private static BlockPos ground(Level level) {
		BlockPos pos = Minecraft.getInstance().player.blockPosition();
		while (level.getBlockState(pos).isAir() && pos.getY() > level.getMinY()) {
			pos = pos.below();
		}
		return pos;
	}

	private interface Problem {
		@Nullable String find() throws ReflectiveOperationException;
	}

	private static void report(String check, Level level, Problem problem) {
		String found;
		try {
			found = problem.find();
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			found = (e.getCause() != null ? e.getCause() : e).toString();
		}
		Checks.report(check, level, found);
	}

	private static Object field(Object of, String name) throws ReflectiveOperationException {
		for (Class<?> type = of.getClass(); type != null; type = type.getSuperclass()) {
			for (Field field : type.getDeclaredFields()) {
				if (field.getName().equals(name)) {
					field.setAccessible(true);
					return field.get(of);
				}
			}
		}
		throw new NoSuchFieldException(of.getClass().getName() + "." + name);
	}

	private static @Nullable Method declaring(Object of, String name) {
		for (Method method : of.getClass().getDeclaredMethods()) {
			if (method.getName().equals(name)) {
				method.setAccessible(true);
				return method;
			}
		}
		return null;
	}
}
