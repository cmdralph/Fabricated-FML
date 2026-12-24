package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.management.ManagementFactory;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.jetbrains.annotations.Nullable;

/** What only a client can see of a Forge mod beside Fabric mods. Only a client loads this class. */
final class ClientChecks {
	private static final ModelProperty<String> ASKED = new ModelProperty<>();
	private static final String GIVEN = "given";

	private static boolean done;

	/** A model of Forge's that notes what its quads were asked with. */
	private static final class Noting extends BakedModelWrapper<BakedModel> {
		private @Nullable String data;
		private @Nullable RenderType layer;

		private Noting(BakedModel model) {
			super(model);
		}

		@Override
		public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
			return modelData.derive().with(ASKED, GIVEN).build();
		}

		@Override
		public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData modelData,
				@Nullable RenderType renderType) {
			data = modelData.get(ASKED);
			layer = renderType;
			return super.getQuads(state, side, random, modelData, renderType);
		}
	}

	private static @Nullable Noting inside;

	private ClientChecks() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, ModelEvent.ModifyBakingResult.class, event -> {
			BlockState pane = DrawnBlocks.PANE.get().defaultBlockState();
			event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(pane), (key, model) -> {
				inside = new Noting(model);
				return Wrappers.wrap(inside, false);
			});
			BlockState sheet = DrawnBlocks.SHEET.get().defaultBlockState();
			event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(sheet),
					(key, model) -> Wrappers.wrap(model, true));
		});
		// While the code still runs as written, so that what it makes is made.
		modBus.addListener(EventPriority.NORMAL, false, FMLClientSetupEvent.class, event -> unallocated());
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, event -> {
			Minecraft minecraft = Minecraft.getInstance();
			if (done || event.phase != TickEvent.Phase.END || minecraft.level == null || minecraft.player == null
					|| minecraft.screen != null) {
				return;
			}
			done = true;
			keys(minecraft);
			wrapped(minecraft);
		});
	}

	@SuppressWarnings("removal") // Forge would have models say their layers, and every chunk build still asks this way
	private static void unallocated() {
		BlockState stone = Blocks.STONE.defaultBlockState();
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
		long thread = Thread.currentThread().getId();
		for (int i = 0; i < 20; i++) ItemBlockRenderTypes.getRenderLayers(stone);
		threads.getThreadAllocatedBytes(thread);
		long before = threads.getThreadAllocatedBytes(thread);
		for (int i = 0; i < 150; i++) ItemBlockRenderTypes.getRenderLayers(stone);
		long made = threads.getThreadAllocatedBytes(thread) - before;
		OnFabric.report("unallocated", made < 1000 ? null : "asking for a block's layers 150 times made " + made + " bytes");
	}

	/** Fabric mods set the game's keys, and read them, with a screen open. */
	private static void keys(Minecraft minecraft) {
		OptionInstance<Boolean> toggle = minecraft.options.toggleCrouch();
		boolean toggled = toggle.get();
		toggle.set(true);
		minecraft.setScreen(new Screen(Component.literal("keys")) {
		});
		KeyMapping forward = minecraft.options.keyUp;
		forward.setDown(true);
		boolean held = forward.isDown();
		forward.setDown(false);
		KeyMapping sneak = minecraft.options.keyShift;
		boolean was = sneak.isDown();
		sneak.setDown(true);
		boolean turned = sneak.isDown() != was;
		sneak.setDown(true); // and back
		minecraft.setScreen(null);
		toggle.set(toggled);
		OnFabric.report("keys", held && turned ? null : "with a screen open, a key set down reads as down: " + held
				+ ", and the key that toggles turned: " + turned);
	}

	@SuppressWarnings({"removal", "deprecation"}) // the game's own way to ask, which Fabric's renderer goes by
	private static void wrapped(Minecraft minecraft) {
		BlockModelShaper models = minecraft.getBlockRenderer().getBlockModelShaper();
		BlockState pane = DrawnBlocks.PANE.get().defaultBlockState();
		BakedModel model = models.getBlockModel(pane);
		RandomSource random = RandomSource.create();
		ChunkRenderTypeSet layers = model.getRenderTypes(pane, random, ModelData.EMPTY);
		ModelData data = model.getModelData(minecraft.level, minecraft.player.blockPosition(), pane, ModelData.EMPTY);
		model.getQuads(pane, Direction.NORTH, random, data, RenderType.cutout());
		String problem = inside == null ? "the block's model was never there to wrap"
				: !layers.asList().equals(List.of(RenderType.cutout())) ? "the wrapper draws in " + layers.asList()
						: !GIVEN.equals(data.get(ASKED)) ? "the wrapper did not hand on the question for model data"
								: GIVEN.equals(inside.data) && inside.layer == RenderType.cutout() ? null
										: "the model inside was asked for quads with " + inside.data + " in " + inside.layer;
		OnFabric.report("wrapped", problem);
		Block sheet = DrawnBlocks.SHEET.get();
		RenderType layer = ItemBlockRenderTypes.getChunkRenderType(sheet.defaultBlockState());
		OnFabric.report("wrapped-layer", layer == RenderType.cutout() ? null
				: "a wrapper drawn through Fabric's renderer leaves its block in " + layer);
	}
}
