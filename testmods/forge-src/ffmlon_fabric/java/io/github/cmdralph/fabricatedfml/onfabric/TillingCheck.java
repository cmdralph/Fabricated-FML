package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.ToolAction;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/**
 * What a hoe does as a Fabric mod says it by Fabric API's registry: for a block of its own, and for one of the game's in
 * place of the game's own. Forge's event goes before, so that a mod can still protect a block or say its own result.
 */
final class TillingCheck {
	private static final String REGISTRY = "net.fabricmc.fabric.api.registry.TillableBlockRegistry";
	private static final int HEIGHT = 220;

	private static @Nullable Block soil;
	private static @Nullable Item blunt;
	/** What the listener does to the next use: nothing, cancel it, or give a state. */
	private static boolean cancels;
	private static @Nullable Block gives;
	private static int asked;

	private TillingCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> {
			event.register(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "soil"),
					() -> soil = new Block(BlockBehaviour.Properties.of()));
			event.register(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "blunt"), () -> blunt = new Blunt());
		});
		modBus.addListener(EventPriority.NORMAL, false, FMLCommonSetupEvent.class, event -> event.enqueueWork(() -> {
			Predicate<UseOnContext> always = context -> true;
			FabricApi.call(REGISTRY, null, "register", soil, always, Blocks.CLAY.defaultBlockState());
			FabricApi.call(REGISTRY, null, "register", Blocks.COARSE_DIRT, always, Blocks.MUD.defaultBlockState());
		}));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, BlockEvent.BlockToolModificationEvent.class, event -> {
			asked++;
			if (cancels) event.setCanceled(true);
			if (gives != null) event.setFinalState(gives.defaultBlockState());
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class,
				event -> OnFabric.report("tilling", problem(event.getServer().overworld())));
	}

	private static @Nullable String problem(ServerLevel level) {
		String problem = wrong(level, soil, Blocks.CLAY, "a Fabric mod's soil");
		if (problem == null) problem = wrong(level, Blocks.COARSE_DIRT, Blocks.MUD, "coarse dirt, for which a Fabric mod says mud,");
		if (problem == null) problem = wrong(level, Blocks.DIRT, Blocks.FARMLAND, "dirt");
		cancels = true;
		if (problem == null) problem = wrong(level, soil, soil, "soil that a mod protects");
		cancels = false;
		gives = Blocks.GLASS;
		if (problem == null) problem = wrong(level, soil, Blocks.GLASS, "soil for which a mod says glass");
		gives = null;
		if (problem == null) problem = wrong(level, new ItemStack(blunt), soil, soil, "soil when it says that it doesn't till");
		// A Fabric mod's tool that does a hoe's work says nothing to Forge.
		if (problem == null) problem = wrong(level, new ItemStack(Items.STICK), soil, Blocks.CLAY, "soil for a stick that borrows its use");
		return problem;
	}

	private static @Nullable String wrong(ServerLevel level, Block tilled, Block expected, String what) {
		return wrong(level, new ItemStack(Items.IRON_HOE), tilled, expected, what);
	}

	private static @Nullable String wrong(ServerLevel level, ItemStack held, Block tilled, Block expected, String what) {
		BlockPos pos = level.getSharedSpawnPos().atY(HEIGHT);
		level.setBlockAndUpdate(pos, tilled.defaultBlockState());
		FakePlayer player = FakePlayerFactory.getMinecraft(level);
		Item hoe = held.getItem() instanceof HoeItem ? held.getItem() : Items.IRON_HOE;
		asked = 0;
		hoe.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, held,
				new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)));
		Block left = level.getBlockState(pos).getBlock();
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		if (left != expected) return "a hoe makes " + left + " of " + what;
		return asked == 1 ? null : "for " + what + " the event came " + asked + " times";
	}

	/** A hoe that tells Forge it does none of a hoe's work. */
	private static final class Blunt extends HoeItem {
		private Blunt() {
			super(Tiers.IRON, 0, 0, new Item.Properties());
		}

		@Override
		public boolean canPerformAction(ItemStack stack, ToolAction action) {
			return false;
		}
	}
}
