package io.github.cmdralph.fabricatedfml.probe;

import com.mojang.serialization.DynamicOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * Tries one entity type, item or menu type of a mod, all within a tick. As with blocks, a record holds only what differs
 * from the ordinary; a menu always has one, with how many slots it has.
 */
final class ThingProbe {
	private static final int ENTITY_TICKS = 5;

	private final TestArea area;
	private final Findings findings;

	ThingProbe(TestArea area, Findings findings) {
		this.area = area;
		this.findings = findings;
	}

	/** Creates one, adds it to the level, ticks it, saves and loads it, and removes it. */
	void entity(Identifier id) {
		ServerLevel level = area.level();
		BlockPos pos = TestArea.ORIGIN.above(10);
		Map<String, Object> record = new TreeMap<>();
		Entity[] made = new Entity[1];
		findings.attempt(record, "created", () -> {
			made[0] = BuiltInRegistries.ENTITY_TYPE.getValue(id).create(level, EntitySpawnReason.COMMAND);
			if (made[0] == null) {
				record.put("created", "nothing");
			}
		});
		Entity entity = made[0];
		if (entity != null) {
			findings.attempt(record, "added", () -> {
				entity.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
				if (!level.addFreshEntity(entity)) {
					record.put("added", "refused");
				}
			});
			findings.attempt(record, "tick", () -> {
				for (int i = 0; i < ENTITY_TICKS && !entity.isRemoved(); i++) {
					entity.setOldPosAndRot();
					entity.tickCount++;
					entity.tick();
				}
			});
			findings.attempt(record, "saved", () -> save(entity, record));
			findings.attempt(record, "capabilities", () -> answers(record, Answers.entity(entity)));
			findings.attempt(record, "removed", entity::discard);
		}
		area.clear(findings, pos);
		findings.put("entities", id.toString(), record);
	}

	private void save(Entity entity, Map<String, Object> record) {
		ServerLevel level = area.level();
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
		if (!entity.save(output)) {
			record.put("saved", "is not saved");
			return;
		}
		CompoundTag saved = output.buildResult();
		Entity loaded = EntityType.loadEntityRecursive(
				TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved), level, EntitySpawnReason.LOAD,
				one -> one);
		if (loaded == null || loaded.getType() != entity.getType()) {
			record.put("saved", "can't be loaded");
		}
	}

	/** Sends a stack through both its codecs, and uses it in the air and on a block. */
	void item(Identifier id) {
		BlockPos pos = TestArea.ORIGIN;
		Map<String, Object> record = new TreeMap<>();
		ItemStack[] made = new ItemStack[1];
		findings.attempt(record, "stack", () -> made[0] = new ItemStack(BuiltInRegistries.ITEM.getValue(id)));
		ItemStack stack = made[0];
		if (stack != null) {
			findings.attempt(record, "codec", () -> codec(stack, record));
			findings.attempt(record, "sent", () -> send(stack, record));
			findings.attempt(record, "capabilities", () -> answers(record, Answers.item(stack)));
			findings.attempt(record, "used", () -> {
				FakePlayer player = area.player(pos);
				player.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
				InteractionResult result = player.gameMode.useItem(player, area.level(), player.getMainHandItem(),
						InteractionHand.MAIN_HAND);
				player.stopUsingItem();
				ordinary(record, "used", result.getClass().getSimpleName());
			});
			findings.attempt(record, "used_on_a_block", () -> {
				area.level().setBlock(pos.below(), Blocks.STONE.defaultBlockState(), TestArea.QUIETLY);
				ordinary(record, "used_on_a_block", area.useOn(area.player(pos), stack.copy(), pos.below()));
			});
			area.clear(findings, pos);
		}
		findings.put("items", id.toString(), record);
	}

	private static void ordinary(Map<String, Object> record, String field, String result) {
		if (!result.equals("Pass")) {
			record.put(field, result);
		}
	}

	private static void answers(Map<String, Object> record, List<String> answers) {
		if (!answers.isEmpty()) {
			record.put("capabilities", answers);
		}
	}

	private void codec(ItemStack stack, Map<String, Object> record) {
		DynamicOps<Tag> ops = area.level().registryAccess().createSerializationContext(NbtOps.INSTANCE);
		ItemStack read = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, stack).getOrThrow()).getOrThrow();
		if (!ItemStack.matches(stack, read)) {
			record.put("codec", "is read differently");
		}
	}

	private void send(ItemStack stack, Map<String, Object> record) {
		RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), area.level().registryAccess(),
				ConnectionType.NEOFORGE);
		try {
			ItemStack.STREAM_CODEC.encode(buffer, stack);
			if (!ItemStack.matches(stack, ItemStack.STREAM_CODEC.decode(buffer))) {
				record.put("sent", "arrives different");
			}
		} finally {
			buffer.release();
		}
	}

	/** Opens one for the fake player's inventory. One that needs what a server sends along throws, on every platform. */
	void menu(Identifier id) {
		Map<String, Object> record = new TreeMap<>();
		findings.attempt(record, "opened", () -> {
			MenuType<?> type = BuiltInRegistries.MENU.getValue(id);
			FakePlayer player = area.player(TestArea.ORIGIN);
			AbstractContainerMenu menu = type.create(1, player.getInventory());
			record.put("slots", menu.slots.size());
			menu.removed(player);
		});
		area.clear(findings, TestArea.ORIGIN);
		findings.put("menus", id.toString(), record);
	}
}
