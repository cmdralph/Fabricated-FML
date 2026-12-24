package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.cmdralph.fabricatedfml.forge.WrappedModels;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * Fabric API's wrapper, which its mods put around models, hands on the game's methods alone, so that a Forge model inside
 * lost what Forge asks more: its model data, render types and particle, and as an item its transforms and passes. These
 * are Forge's methods, handed on as well.
 */
@Mixin(ForwardingBakedModel.class)
abstract class ForwardingBakedModelMixin implements BakedModel {
	@Shadow(remap = false)
	protected BakedModel wrapped;

	/** The wrapper alone, kept, as every item drawn asks for its passes. */
	@Unique
	private List<BakedModel> ffml$alone;

	/** Asked of the wrapper by the game's method, which a mod's wrapper may change, and of the model inside as asked here. */
	public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType layer) {
		WrappedModels.Asked asked = WrappedModels.ASKED.get();
		Object wrapper = asked.wrapper;
		ModelData outerData = asked.data;
		RenderType outerLayer = asked.layer;
		asked.wrapper = this;
		asked.data = data;
		asked.layer = layer;
		try {
			return getQuads(state, side, random);
		} finally {
			asked.wrapper = wrapper;
			asked.data = outerData;
			asked.layer = outerLayer;
		}
	}

	@WrapOperation(method = "getQuads(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;"
			+ "Lnet/minecraft/util/RandomSource;)Ljava/util/List;", at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/resources/model/BakedModel;getQuads(Lnet/minecraft/world/level/block/state/BlockState;"
							+ "Lnet/minecraft/core/Direction;Lnet/minecraft/util/RandomSource;)Ljava/util/List;"))
	private List<BakedQuad> ffml$asAsked(BakedModel model, BlockState state, Direction side, RandomSource random,
			Operation<List<BakedQuad>> original) {
		WrappedModels.Asked asked = WrappedModels.ASKED.get();
		// Not through the operation, which puts the arguments in an array for every face of every item a wrapper draws.
		if (asked.wrapper != this) return model.getQuads(state, side, random);
		return model.getQuads(state, side, random, asked.data, asked.layer);
	}

	/** A wrapper that says otherwise than the model inside about ambient occlusion keeps its say. */
	public boolean useAmbientOcclusion(BlockState state) {
		boolean own = useAmbientOcclusion();
		return own == wrapped.useAmbientOcclusion() ? wrapped.useAmbientOcclusion(state) : own;
	}

	public boolean useAmbientOcclusion(BlockState state, RenderType layer) {
		boolean own = useAmbientOcclusion();
		return own == wrapped.useAmbientOcclusion() ? wrapped.useAmbientOcclusion(state, layer) : own;
	}

	/**
	 * Placed by the model inside, which may pick another model for the view. Where it picks itself, the wrapper stays, whose
	 * quads may be other ones. A wrapper with transforms of its own places itself.
	 */
	public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean leftHand) {
		if (getTransforms() != wrapped.getTransforms()) {
			getTransforms().getTransform(context).apply(leftHand, pose);
			return this;
		}
		BakedModel picked = wrapped.applyTransform(context, pose, leftHand);
		return picked == wrapped ? this : picked;
	}

	/** The passes of the model inside; where it is its own only pass, the wrapper is, for the same reason as above. */
	public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
		List<BakedModel> passes = wrapped.getRenderPasses(stack, fabulous);
		if (passes.size() != 1 || passes.get(0) != wrapped) return passes;
		if (ffml$alone == null) ffml$alone = List.of((BakedModel) this);
		return ffml$alone;
	}

	public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		return wrapped.getModelData(level, pos, state, data);
	}

	public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
		return wrapped.getRenderTypes(state, random, data);
	}

	public List<RenderType> getRenderTypes(ItemStack stack, boolean fabulous) {
		return wrapped.getRenderTypes(stack, fabulous);
	}

	/** A wrapper with a particle of its own keeps it. */
	public TextureAtlasSprite getParticleIcon(ModelData data) {
		TextureAtlasSprite own = getParticleIcon();
		return own == wrapped.getParticleIcon() ? wrapped.getParticleIcon(data) : own;
	}
}
