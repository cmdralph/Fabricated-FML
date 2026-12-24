package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.DyeableHorseArmorItem;
import net.minecraft.world.item.HorseArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * What a mod makes with constructors that Forge adds to the game's classes and with a constant that it adds to one of the
 * game's enums.
 */
final class MadeCheck {
	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);

	private static final RegistryObject<FenceGateBlock> GATE = BLOCKS.register("gate", () -> new FenceGateBlock(
			BlockBehaviour.Properties.of(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundEvents.AMETHYST_BLOCK_BREAK));
	private static final ResourceLocation WORN = FfmlTest.id("textures/entity/worn.png");
	private static final RegistryObject<HorseArmorItem> ARMOR =
			ITEMS.register("horse_armor", () -> new HorseArmorItem(6, WORN, new Item.Properties()));
	private static final RegistryObject<HorseArmorItem> DYED =
			ITEMS.register("dyed_horse_armor", () -> new DyeableHorseArmorItem(4, WORN, new Item.Properties()));
	private static final RegistryObject<Item> WAND = ITEMS.register("wand", Wand::new);

	/** What is heard at the place of the gate while the check opens and closes it. */
	private static final List<SoundEvent> HEARD = new ArrayList<>();
	private static volatile @Nullable BlockPos listening;

	private MadeCheck() {
	}

	/** Its user moves in a way of the mod's own. */
	private static final class Wand extends Item {
		Wand() {
			super(new Item.Properties());
		}

		@Override
		public UseAnim getUseAnimation(ItemStack stack) {
			return UseAnim.CUSTOM;
		}

		@Override
		public int getUseDuration(ItemStack stack) {
			return 40;
		}
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		ITEMS.register(modBus);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayLevelSoundEvent.AtPosition.class, event -> {
			BlockPos pos = listening;
			if (pos != null && !event.getLevel().isClientSide && BlockPos.containing(event.getPosition()).equals(pos)
					&& event.getSound() != null) {
				HEARD.add(event.getSound().value());
			}
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		Checks.run("made", level, () -> {
			String problem = gate(level, pos, GATE.get(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundEvents.AMETHYST_BLOCK_BREAK);
			if (problem == null) problem = gate(level, pos, Blocks.OAK_FENCE_GATE, SoundEvents.FENCE_GATE_OPEN, SoundEvents.FENCE_GATE_CLOSE);
			if (problem == null) problem = armor();
			return problem != null ? problem : wand(level, pos);
		});
	}

	/** Opens and closes a gate by hand and by redstone. */
	private static @Nullable String gate(ServerLevel level, BlockPos pos, Block gate, SoundEvent open, SoundEvent close) {
		FakePlayer player = Players.fake(level, "porter");
		player.setPos(Vec3.atBottomCenterOf(pos.above(2)));
		HEARD.clear();
		try {
			level.setBlockAndUpdate(pos, gate.defaultBlockState());
			listening = pos;
			Players.use(level, player, pos, ItemStack.EMPTY);
			if (!level.getBlockState(pos).getValue(FenceGateBlock.OPEN)) return gate + " did not open";
			Players.use(level, player, pos, ItemStack.EMPTY);
			level.setBlockAndUpdate(pos.below(), Blocks.REDSTONE_BLOCK.defaultBlockState());
			level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());
			List<SoundEvent> expected = List.of(open, close, open, close);
			return HEARD.equals(expected) ? null : gate + " sounded " + HEARD.stream().map(SoundEvent::getLocation).toList()
					+ " when it was opened and closed twice";
		} finally {
			listening = null;
			Players.clear(level, pos);
		}
	}

	private static @Nullable String armor() {
		if (!ARMOR.get().getTexture().equals(WORN) || ARMOR.get().getProtection() != 6) {
			return "horse armor made with a location has the texture " + ARMOR.get().getTexture() + " and protects by "
					+ ARMOR.get().getProtection();
		}
		if (!DYED.get().getTexture().equals(WORN)) return "dyeable horse armor has the texture " + DYED.get().getTexture();
		ResourceLocation iron = ((HorseArmorItem) Items.IRON_HORSE_ARMOR).getTexture();
		return iron.toString().equals("minecraft:textures/entity/horse/armor/horse_armor_iron.png") ? null
				: "the game's iron horse armor has the texture " + iron;
	}

	private static @Nullable String wand(ServerLevel level, BlockPos pos) {
		UseAnim[] all = UseAnim.values();
		if (all[all.length - 1] != UseAnim.CUSTOM || UseAnim.CUSTOM.ordinal() != all.length - 1
				|| UseAnim.valueOf("CUSTOM") != UseAnim.CUSTOM) {
			return "the ways to use an item are " + List.of(all);
		}
		ArmorStand user = new ArmorStand(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		user.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(WAND.get()));
		user.startUsingItem(InteractionHand.MAIN_HAND);
		for (int i = 0; i < 10; i++) user.tick();
		return user.getUseItemRemainingTicks() == 30 ? null
				: "after 10 of 40 ticks of use the wand has " + user.getUseItemRemainingTicks() + " left";
	}
}
