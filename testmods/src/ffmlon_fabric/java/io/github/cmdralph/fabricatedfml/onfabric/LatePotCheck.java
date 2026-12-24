package io.github.cmdralph.fabricatedfml.onfabric;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * A pot made before its plant is registered, both put straight into the game's registries, as a Fabric mod does it. A player
 * puts the plant into an empty pot of the game's.
 */
final class LatePotCheck {
	private static final Identifier PLANT = Identifier.fromNamespaceAndPath(OnFabric.ID, "late_plant");
	private static final Identifier POT = Identifier.fromNamespaceAndPath(OnFabric.ID, "potted_late_plant");
	private static final int HEIGHT = 200;

	private LatePotCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(RegisterEvent.class, event -> {
			if (event.getRegistryKey().equals(Registries.BLOCK)) makeBlocks();
			else if (event.getRegistryKey().equals(Registries.ITEM)) makeItem();
		});
		NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> OnFabric.report("pot", potted(event.getServer().overworld())));
	}

	private static BlockBehaviour.Properties plain(Identifier id) {
		return BlockBehaviour.Properties.of().setId(ResourceKey.create(Registries.BLOCK, id)).noLootTable();
	}

	@SuppressWarnings("deprecation") // The game's constructor, which NeoForge marks for mods.
	private static void makeBlocks() {
		Block plant = new Block(plain(PLANT));
		Block pot = new FlowerPotBlock(plant, plain(POT));
		Registry.register(BuiltInRegistries.BLOCK, PLANT, plant);
		Registry.register(BuiltInRegistries.BLOCK, POT, pot);
	}

	private static void makeItem() {
		Item.Properties properties = new Item.Properties().setId(ResourceKey.create(Registries.ITEM, PLANT));
		Registry.register(BuiltInRegistries.ITEM, PLANT, new BlockItem(BuiltInRegistries.BLOCK.getValue(PLANT), properties));
	}

	private static String potted(ServerLevel level) {
		BlockPos pos = level.getRespawnData().pos().atY(HEIGHT);
		level.setBlockAndUpdate(pos, Blocks.FLOWER_POT.defaultBlockState());
		FakePlayer player = FakePlayerFactory.get(level,
				new GameProfile(UUID.nameUUIDFromBytes(OnFabric.ID.getBytes(StandardCharsets.UTF_8)), OnFabric.ID));
		ItemStack plant = new ItemStack(BuiltInRegistries.ITEM.getValue(PLANT));
		player.setItemInHand(InteractionHand.MAIN_HAND, plant);
		level.getBlockState(pos).useItemOn(plant, level, player, InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
		String problem = level.getBlockState(pos).is(BuiltInRegistries.BLOCK.getValue(POT)) ? null
				: "an empty pot used with a plant whose pot was made before it is now " + level.getBlockState(pos);
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		return problem;
	}
}
