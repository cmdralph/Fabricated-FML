package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.model.DelegateBlockStateModel;
import net.neoforged.neoforge.client.model.block.CustomUnbakedBlockStateModel;

/** A kind of block model of the mod's own, which a block state names as one model and in a list with one of the game's. */
public final class ModelKindCheck {
	private static final int DRAWS = 64;
	private static int marked;

	private ModelKindCheck() {
	}

	static void register(IEventBus modBus) {
		ModelKinds.register(modBus, "marked", Unbaked.CODEC);
	}

	public static void check(Level level) {
		String problem = problem("one model", FfmlTest.MARKED.get().defaultBlockState(), DRAWS, DRAWS);
		if (problem == null) {
			problem = problem("a list", FfmlTest.MARKED.get().defaultBlockState().setValue(RedstoneLampBlock.LIT, true), 1, DRAWS - 1);
		}
		Checks.report("model", level, problem);
	}

	/** Draws a state often, so that a list of models gives each of them. */
	private static String problem(String what, BlockState state, int least, int most) {
		BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
		marked = 0;
		// One source for all: the first numbers of sources with seeds in a row are alike.
		RandomSource random = RandomSource.create(42);
		for (int i = 0; i < DRAWS; i++) {
			List<BlockStateModelPart> parts = new ArrayList<>();
			model.collectParts(BlockAndTintGetter.EMPTY, BlockPos.ZERO, state, random, parts);
			if (parts.size() != 1) return what + " has " + parts.size() + " parts, not those of a cube";
		}
		return marked >= least && marked <= most ? null : what + " drew the mod's kind of model " + marked + " times of " + DRAWS;
	}

	private record Unbaked(SingleVariant.Unbaked wrapped) implements CustomUnbakedBlockStateModel {
		private static final MapCodec<Unbaked> CODEC = SingleVariant.Unbaked.MAP_CODEC.xmap(Unbaked::new, Unbaked::wrapped);

		@Override
		public BlockStateModel bake(ModelBaker baker) {
			return new Baked(wrapped.bake(baker));
		}

		@Override
		public void resolveDependencies(Resolver resolver) {
			wrapped.resolveDependencies(resolver);
		}

		@Override
		public MapCodec<Unbaked> codec() {
			return CODEC;
		}
	}

	private static final class Baked extends DelegateBlockStateModel {
		private Baked(BlockStateModel delegate) {
			super(delegate);
		}

		@Override
		public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> parts) {
			marked++;
			super.collectParts(level, pos, state, random, parts);
		}
	}
}
