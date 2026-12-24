package io.github.cmdralph.fabricatedfml.onfabric;

import com.mojang.blaze3d.vertex.PoseStack;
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
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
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

	/**
	 * A model of Forge's that notes what its quads were asked with, and answers what Forge asks of a model more than the game
	 * otherwise than the model it is made of would.
	 */
	private static final class Noting extends BakedModelWrapper<BakedModel> {
		private @Nullable String data;
		private @Nullable RenderType layer;
		private @Nullable ItemDisplayContext placed;

		private Noting(BakedModel model) {
			super(model);
		}

		private BakedModel getOriginal() {
			return originalModel;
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

		@Override
		public boolean useAmbientOcclusion(BlockState state) {
			return false;
		}

		@Override
		public boolean useAmbientOcclusion(BlockState state, RenderType renderType) {
			return true;
		}

		/** Another model on the ground, itself everywhere else. */
		@Override
		public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean leftHand) {
			placed = context;
			return context == ItemDisplayContext.GROUND ? originalModel : this;
		}

		/** Another model for the one setting, itself for the other. */
		@Override
		public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
			return List.of(fabulous ? originalModel : this);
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
			BlockState sheet = DrawnBlocks.SHEET.get().defaultBlockState().setValue(RedstoneLampBlock.LIT, true);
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
			wrappedItem(minecraft);
			wrappedUnallocated(minecraft);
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
		OptionInstance<Boolean> crouch = minecraft.options.toggleCrouch();
		OptionInstance<Boolean> sprint = minecraft.options.toggleSprint();
		boolean crouchToggled = crouch.get();
		boolean sprintToggled = sprint.get();
		crouch.set(false); // held, as the game comes
		sprint.set(false);
		minecraft.setScreen(new Screen(Component.literal("keys")) {
		});
		boolean forward = heldDown(minecraft.options.keyUp);
		boolean sneaking = heldDown(minecraft.options.keyShift);
		boolean sprinting = heldDown(minecraft.options.keySprint);
		crouch.set(true);
		KeyMapping sneak = minecraft.options.keyShift;
		boolean was = sneak.isDown();
		sneak.setDown(true);
		boolean turned = sneak.isDown() != was;
		sneak.setDown(true); // and back
		minecraft.setScreen(null);
		crouch.set(crouchToggled);
		sprint.set(sprintToggled);
		OnFabric.report("keys", forward && sneaking && sprinting && turned ? null
				: "with a screen open, a key set down reads as down, and as up again once let go: forward " + forward + ", sneak "
						+ sneaking + ", sprint " + sprinting + ", and the key that toggles turned: " + turned);
	}

	private static boolean heldDown(KeyMapping key) {
		key.setDown(true);
		boolean down = key.isDown();
		key.setDown(false);
		return down && !key.isDown();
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
				: "a wrapper drawn through Fabric's renderer around the model of one state leaves its block in " + layer);
	}

	/** What the game asks of an item's model to draw it, of the wrapper around the pane's. */
	@SuppressWarnings("deprecation") // the models by state are how the wrapper is found
	private static void wrappedItem(Minecraft minecraft) {
		BlockState pane = DrawnBlocks.PANE.get().defaultBlockState();
		BakedModel model = minecraft.getBlockRenderer().getBlockModelShaper().getBlockModel(pane);
		Noting noting = inside;
		if (noting == null) {
			OnFabric.report("wrapped-item", "the block's model was never there to wrap");
			return;
		}
		PoseStack pose = new PoseStack();
		BakedModel held = model.applyTransform(ItemDisplayContext.GUI, pose, false);
		ItemDisplayContext placed = noting.placed;
		BakedModel dropped = model.applyTransform(ItemDisplayContext.GROUND, pose, false);
		ItemStack stack = new ItemStack(Blocks.STONE);
		List<BakedModel> own = model.getRenderPasses(stack, false);
		List<BakedModel> others = model.getRenderPasses(stack, true);
		boolean shaded = model.useAmbientOcclusion(pane);
		boolean shadedInCutout = model.useAmbientOcclusion(pane, RenderType.cutout());
		String problem = placed != ItemDisplayContext.GUI || held != model
				? "the model inside did not place the item, or its wrapper did not stay: " + placed + ", " + held
				: dropped != noting.getOriginal() ? "the model inside picked another model for the ground, and got " + dropped
						: !own.equals(List.of(model)) ? "the model's one pass of itself is not the wrapper: " + own
								: !others.equals(List.of(noting.getOriginal())) ? "the passes of the model inside are lost: " + others
										: shaded || !shadedInCutout ? "ambient occlusion by state " + shaded + ", by layer " + shadedInCutout : null;
		OnFabric.report("wrapped-item", problem);
	}

	/** The game asks a wrapper for its quads face by face, of every item it draws. */
	@SuppressWarnings("deprecation") // the game's own way to ask, and the models by state are how the wrapper is found
	private static void wrappedUnallocated(Minecraft minecraft) {
		BlockState pane = DrawnBlocks.PANE.get().defaultBlockState();
		BakedModel model = minecraft.getBlockRenderer().getBlockModelShaper().getBlockModel(pane);
		RandomSource random = RandomSource.create();
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
		long thread = Thread.currentThread().getId();
		for (int i = 0; i < 20; i++) model.getQuads(pane, Direction.NORTH, random);
		threads.getThreadAllocatedBytes(thread);
		long before = threads.getThreadAllocatedBytes(thread);
		for (int i = 0; i < 150; i++) model.getQuads(pane, Direction.NORTH, random);
		long made = threads.getThreadAllocatedBytes(thread) - before;
		OnFabric.report("wrapped-unallocated", made < 1000 ? null : "asking a wrapper for quads 150 times made " + made + " bytes");
	}
}
