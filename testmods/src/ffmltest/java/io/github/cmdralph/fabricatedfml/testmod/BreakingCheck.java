package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.state.level.BlockBreakingRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
import org.jspecify.annotations.Nullable;

/** A model of a mod's own is asked for the parts of the cracks on its block, from 26.4 on knowing the block's place. */
final class BreakingCheck {
	/** The level the model was last asked about. */
	private static @Nullable BlockAndTintGetter asked;

	private BreakingCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(ModelEvent.ModifyBakingResult.class, event -> {
			BlockState porous = PorousBlock.POROUS.get().defaultBlockState();
			var models = event.getBakingResult().blockStateModels();
			models.put(porous, new Asking(models.get(porous)));
		});
	}

	static @Nullable String find() throws ReflectiveOperationException {
		BlockPos pos = Minecraft.getInstance().player.blockPosition();
		BlockBreakingRenderState breaking = new BlockBreakingRenderState(pos, PorousBlock.POROUS.get().defaultBlockState(), 3);
		LevelRenderState render = new LevelRenderState();
		render.cameraRenderState.pos = Vec3.ZERO;
		render.blockBreakingRenderStates.add(breaking);
		Object collector = Proxy.newProxyInstance(BreakingCheck.class.getClassLoader(), new Class<?>[] {SubmitNodeCollector.class},
				(proxy, method, arguments) -> null);
		Method submit = LevelRenderer.class.getDeclaredMethod("submitBlockDestroyAnimation", PoseStack.class,
				SubmitNodeCollector.class, LevelRenderState.class);
		submit.setAccessible(true);
		asked = null;
		submit.invoke(Minecraft.getInstance().levelRenderer, new PoseStack(), collector, render);
		if (asked == null) {
			return "the block's own model was not asked for the cracks' parts";
		}
		// From 26.4 on the render state is the level that NeoForge asks with, and carries the block entity's model data.
		return (Object) breaking instanceof BlockAndTintGetter && asked != (Object) breaking
				? "the model was asked about " + asked + " and not about the block being broken" : null;
	}

	/** The baked model of the block, which notes what it is asked about. */
	@SuppressWarnings("deprecation") // the game's methods, which NeoForge deprecates for those with a level
	private record Asking(BlockStateModel original) implements DynamicBlockStateModel {
		@Override
		public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random,
				List<BlockStateModelPart> parts) {
			asked = level;
			original.collectParts(random, parts);
		}

		@Override
		public Material.Baked particleMaterial() {
			return original.particleMaterial();
		}

		@Override
		public int materialFlags() {
			return original.materialFlags();
		}
	}
}
