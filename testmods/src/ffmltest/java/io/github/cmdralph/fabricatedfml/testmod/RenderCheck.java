package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.CustomBlockOutlineRenderer;
import net.neoforged.neoforge.client.event.ConfigureMainRenderTargetEvent;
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
	/** What the screen effect event is asked about while this check draws, and null otherwise. */
	private static @Nullable List<String> covering;
	private static boolean overlayAsked;
	private static boolean mainTargetAsked;

	private RenderCheck() {
	}

	static void register(IEventBus modBus) {
		NeoForge.EVENT_BUS.addListener(ExtractBlockOutlineRenderStateEvent.class, RenderCheck::outline);
		ScreenEffectEvents.register();
		OilOverlay.register(modBus);
		BreakingCheck.register(modBus);
		SpriteSourceCheck.register(modBus);
		modBus.addListener(ConfigureMainRenderTargetEvent.class, event -> {
			mainTargetAsked = true;
			// NeoForge's beta of 26.4.1 crashes on a stencil: the game's passes there want a depth format without one.
			if (stencils()) event.enableStencil();
		});
	}

	public static void check(Level level) {
		report("outline", level, () -> outlineOf(level));
		report("overlay", level, () -> overlaysOf(level));
		report("stencil", level, RenderCheck::stencil);
		report("faces", level, () -> FluidCheck.find(level));
		report("cracks", level, BreakingCheck::find);
		report("sprites", level, SpriteSourceCheck::find);
	}

	private static boolean stencils() {
		return !SharedConstants.getCurrentVersion().name().startsWith("26.4");
	}

	/** The main render target is made as a mod asks, with a stencil buffer where the version has such a format. */
	private static @Nullable String stencil() throws ReflectiveOperationException {
		if (!mainTargetAsked) {
			return "ConfigureMainRenderTargetEvent was not posted";
		}
		Minecraft minecraft = Minecraft.getInstance();
		Object owner = Arrays.stream(Minecraft.class.getDeclaredFields()).anyMatch(one -> one.getName().equals("mainRenderTarget"))
				? minecraft : minecraft.gameRenderer;
		Object format = ((RenderTarget) field(owner, "mainRenderTarget")).getDepthTexture().getFormat();
		// 26.1 names its formats TextureFormat, of which the game here has none with a stencil.
		Class<?> type = ((Enum<?>) format).getDeclaringClass();
		if (type.getSimpleName().equals("TextureFormat") || !stencils()) {
			return null;
		}
		return (boolean) type.getMethod("hasStencilAspect").invoke(format) ? null
				: "the main render target's depth format " + format + " has no stencil";
	}

	/** Whether the check asks now; what it asks about is cancelled, so nothing is drawn. */
	static boolean covers(String type, BlockState state, BlockPos pos) {
		if (covering == null) {
			return false;
		}
		covering.add(type + " " + state.getBlock() + " " + pos.toShortString());
		return true;
	}

	static void overlayAsked() {
		overlayAsked = true;
	}

	/**
	 * A mod is asked about a block around the head, with where it is, and about the fire on a burning player, and a
	 * mod's fluid about its overlay.
	 */
	private static @Nullable String overlaysOf(Level level) throws ReflectiveOperationException {
		LocalPlayer player = Minecraft.getInstance().player;
		BlockPos eyes = BlockPos.containing(player.getEyePosition());
		BlockState before = level.getBlockState(eyes);
		int burning = player.getRemainingFireTicks();
		List<String> asked = new ArrayList<>();
		try {
			// The client's own world, for the length of this method: nothing ticks in between.
			level.setBlock(eyes, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
			player.setRemainingFireTicks(20);
			covering = asked;
			drawOverlays();
			covering = null;
			// Nothing cancels the fire now, and there is no collector to draw it with.
			player.setRemainingFireTicks(burning);
			level.setBlock(eyes, DrownCheck.OIL.get().defaultBlockState(), Block.UPDATE_CLIENTS);
			Method fluids = Entity.class.getDeclaredMethod("updateFluidInteraction");
			fluids.setAccessible(true);
			fluids.invoke(player);
			overlayAsked = false;
			drawOverlays();
		} finally {
			covering = null;
			player.setRemainingFireTicks(burning);
			level.setBlock(eyes, before, Block.UPDATE_CLIENTS);
		}
		String block = "BLOCK " + Blocks.STONE + " " + eyes.toShortString();
		String fire = "FIRE " + Blocks.FIRE + " " + player.blockPosition().toShortString();
		if (!asked.contains(block) || !asked.contains(fire)) {
			return "the screen effect event was asked about " + asked + ", not about " + block + " and " + fire;
		}
		return overlayAsked ? null : "the mod's fluid around the eyes was not asked for its overlay";
	}

	/** Calls what finds and draws the screen's overlays, which is another method on almost every version. */
	private static void drawOverlays() throws ReflectiveOperationException {
		Minecraft minecraft = Minecraft.getInstance();
		Object camera = field(minecraft.gameRenderer, "mainCamera");
		Object effects = field(minecraft.gameRenderer, "screenEffectRenderer");
		Method draw = declaring(effects, "renderScreenEffect");
		if (draw == null) {
			draw = declaring(effects, "submit");
		}
		if (draw.getParameterTypes()[0] == boolean.class) {
			// First person, awake, no HUD, and so nothing that needs the collector.
			draw.invoke(effects, true, false, 0f, null, true);
			return;
		}
		Object extractor = field(minecraft, "levelExtractor");
		Method extract = declaring(extractor, "extractPlayerState");
		Class<?> state = extract.getParameterTypes()[3];
		extract.invoke(extractor, camera, field(minecraft, "deltaTracker"), 0f, state.getConstructor().newInstance());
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

	interface Problem {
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
