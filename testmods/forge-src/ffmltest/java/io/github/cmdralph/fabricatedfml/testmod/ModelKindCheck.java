package io.github.cmdralph.fabricatedfml.testmod;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.geometry.IGeometryBakingContext;
import net.minecraftforge.client.model.geometry.IGeometryLoader;
import net.minecraftforge.client.model.geometry.IUnbakedGeometry;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A kind of model of the mod's own, read where a model file names its loader, on its own and within a composite model.
 * Its blocks are drawn with it, and it is asked for their quads with the number their block entity hands over and in
 * the layer the file names. A plain model's file names its layer too.
 */
final class ModelKindCheck {
	private static final int WAIT_TICKS = 150;
	/** What was asked for while chunks were built, by the threads that build them. */
	private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();
	private static final BlockPos[] PLACES = new BlockPos[2];
	private static final BlockState[] BEFORE = new BlockState[2];

	/** Draws what a model of the game's draws. */
	private static final class Marked implements IUnbakedGeometry<Marked> {
		private final String name;
		private final ResourceLocation base;

		private Marked(JsonObject json, JsonDeserializationContext context) {
			name = GsonHelper.getAsString(json, "name");
			base = ResourceLocation.parse(GsonHelper.getAsString(json, "base"));
		}

		@Override
		public void resolveParents(Function<ResourceLocation, UnbakedModel> modelGetter, IGeometryBakingContext context) {
			modelGetter.apply(base).resolveParents(modelGetter);
		}

		@Override
		public BakedModel bake(IGeometryBakingContext context, ModelBaker baker,
				Function<Material, TextureAtlasSprite> spriteGetter, ModelState modelState, ItemOverrides overrides,
				ResourceLocation modelLocation) {
			ResourceLocation hint = context.getRenderTypeHint();
			return new Drawn(baker.bake(base, modelState, spriteGetter), name,
					hint == null ? null : context.getRenderType(hint).block());
		}
	}

	private static final class Drawn extends BakedModelWrapper<BakedModel> {
		private final String name;
		private final @Nullable RenderType layer;

		private Drawn(BakedModel base, String name, @Nullable RenderType layer) {
			super(base);
			this.name = name;
			this.layer = layer;
		}

		@Override
		public ChunkRenderTypeSet getRenderTypes(@NotNull BlockState state, @NotNull RandomSource random,
				@NotNull ModelData data) {
			return layer == null ? ChunkRenderTypeSet.none() : ChunkRenderTypeSet.of(layer);
		}

		@Override
		public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side,
				@NotNull RandomSource random, @NotNull ModelData data, @Nullable RenderType renderType) {
			if (state != null && renderType != null) {
				ASKED.add(name + ' ' + data.get(MarkedBlocks.MARK) + (renderType == layer ? "" : " in " + renderType));
			}
			return super.getQuads(state, side, random, data, renderType);
		}
	}

	private ModelKindCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, ModelEvent.RegisterGeometryLoaders.class,
				event -> event.register("marked", (IGeometryLoader<Marked>) Marked::new));
		ClientChecks.step("model", (minecraft, level, tick) -> {
			if (tick == 0) {
				place(minecraft, level);
				return false;
			}
			if (ASKED.size() < 2 && tick < WAIT_TICKS) return false;
			for (int i = 0; i < PLACES.length; i++) {
				level.setBlock(PLACES[i], BEFORE[i], Block.UPDATE_ALL);
			}
			Checks.run("model", level, () -> judge(minecraft));
			return true;
		});
	}

	/** In the section of the camera, which is drawn wherever the player looks. */
	private static void place(Minecraft minecraft, ClientLevel level) {
		BlockPos eye = BlockPos.containing(minecraft.player.getEyePosition());
		int towards = (eye.getX() & 15) < 8 ? 1 : -1;
		Block[] blocks = {MarkedBlocks.ALONE.get(), MarkedBlocks.WITHIN.get()};
		for (int i = 0; i < PLACES.length; i++) {
			PLACES[i] = eye.offset(towards * (2 + i), 0, 0);
			BEFORE[i] = level.getBlockState(PLACES[i]);
			level.setBlock(PLACES[i], blocks[i].defaultBlockState(), Block.UPDATE_ALL);
			BlockEntity entity = level.getBlockEntity(PLACES[i]);
			if (entity != null) entity.requestModelDataUpdate();
		}
	}

	private static @Nullable String judge(Minecraft minecraft) {
		Set<String> wanted = Set.of("alone " + MarkedBlocks.VALUE, "within " + MarkedBlocks.VALUE);
		if (!ASKED.containsAll(wanted)) {
			return "while their chunk was built the mod's models were asked for " + ASKED + ", not " + wanted;
		}
		BlockState plain = FfmlTest.PROBE.get().defaultBlockState();
		ChunkRenderTypeSet layers = minecraft.getBlockRenderer().getBlockModel(plain)
				.getRenderTypes(plain, RandomSource.create(1), ModelData.EMPTY);
		return layers.contains(RenderType.translucent()) && !layers.contains(RenderType.solid()) ? null
				: "the model whose file names the translucent layer is drawn in " + layers.asList();
	}
}
