package io.github.cmdralph.fabricatedfml.probe;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Places each block of a mod, lets it tick for some of the server's ticks, saves and loads its block entity, uses it and
 * breaks it. A record holds only what differs from the ordinary: a block that is placed as it is by default, stays so,
 * does nothing when used and leaves air has none.
 */
final class BlockProbe implements BooleanSupplier {
	private static final int BATCH = 64;
	private static final int ROW = 8;
	private static final int APART = 3;
	private static final int TICKS = 5;
	private static final long SEED = 42;

	private final TestArea area;
	private final Findings findings;
	private final Iterator<Identifier> remaining;
	private final List<Placed> batch = new ArrayList<>();
	private int age; // of the batch, in ticks

	private record Placed(Identifier id, BlockPos pos, BlockState state, Map<String, Object> record) {
	}

	BlockProbe(TestArea area, Findings findings, List<Identifier> blocks) {
		this.area = area;
		this.findings = findings;
		remaining = blocks.iterator();
	}

	/** One tick's work; true once every block is done. */
	@Override
	public boolean getAsBoolean() {
		// What an explosion takes with it and sets on fire is the same in each run then.
		area.level().getRandom().setSeed(SEED);
		if (batch.isEmpty()) {
			while (batch.size() < BATCH && remaining.hasNext()) {
				int at = batch.size();
				batch.add(place(remaining.next(), TestArea.ORIGIN.offset(at % ROW * APART, 0, at / ROW * APART)));
			}
			age = 0;
			return batch.isEmpty();
		}
		if (++age <= TICKS) {
			batch.forEach(this::tick);
			return false;
		}
		batch.forEach(this::finish);
		batch.clear();
		return !remaining.hasNext();
	}

	private Placed place(Identifier id, BlockPos pos) {
		ServerLevel level = area.level();
		Map<String, Object> record = new TreeMap<>();
		findings.attempt(record, "place", () -> {
			BlockState state = BuiltInRegistries.BLOCK.getValue(id).defaultBlockState();
			level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), TestArea.QUIETLY);
			level.setBlock(pos, state, TestArea.QUIETLY);
			if (level.getBlockState(pos) != state) {
				record.put("placed", level.getBlockState(pos).toString());
			}
		});
		return new Placed(id, pos, level.getBlockState(pos), record);
	}

	private void tick(Placed placed) {
		// Once it has thrown, it would throw again.
		if (placed.record.containsKey("tick")) {
			return;
		}
		ServerLevel level = area.level();
		BlockPos pos = placed.pos;
		findings.attempt(placed.record, "tick", () -> {
			BlockEntity entity = level.getBlockEntity(pos);
			if (entity != null) {
				tick(level, pos, level.getBlockState(pos), entity);
			}
			if (age == 2) {
				level.getBlockState(pos).tick(level, pos, RandomSource.create(SEED));
			}
		});
	}

	private static <T extends BlockEntity> void tick(ServerLevel level, BlockPos pos, BlockState state, T entity) {
		@SuppressWarnings("unchecked")
		BlockEntityTicker<T> ticker = state.getTicker(level, (BlockEntityType<T>) entity.getType());
		if (ticker != null) {
			ticker.tick(level, pos, state, entity);
		}
	}

	private void finish(Placed placed) {
		ServerLevel level = area.level();
		BlockPos pos = placed.pos;
		Map<String, Object> record = placed.record;
		findings.attempt(record, "ticked", () -> {
			if (level.getBlockState(pos) != placed.state) {
				record.put("ticked", level.getBlockState(pos).toString());
			}
		});
		findings.attempt(record, "saved", () -> save(level, pos, record));
		findings.attempt(record, "capabilities", () -> {
			List<String> answers = Answers.block(level, pos);
			if (!answers.isEmpty()) {
				record.put("capabilities", answers);
			}
		});
		findings.attempt(record, "used", () -> {
			String result = area.useOn(area.player(pos), ItemStack.EMPTY, pos);
			if (!result.equals("Pass")) {
				record.put("used", result);
			}
		});
		findings.attempt(record, "broken", () -> {
			level.destroyBlock(pos, false);
			if (!level.getBlockState(pos).isAir()) {
				record.put("broken", level.getBlockState(pos).toString());
			}
		});
		area.clear(findings, pos);
		findings.put("blocks", placed.id.toString(), record);
	}

	/** The block entity, written, read into a new one and written again. */
	private static void save(ServerLevel level, BlockPos pos, Map<String, Object> record) {
		BlockEntity entity = level.getBlockEntity(pos);
		if (entity == null) {
			return;
		}
		record.put("block_entity", String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType())));
		HolderLookup.Provider registries = level.registryAccess();
		CompoundTag saved = entity.saveWithFullMetadata(registries);
		BlockEntity loaded = BlockEntity.loadStatic(pos, level.getBlockState(pos), saved, registries);
		if (loaded == null) {
			record.put("saved", "can't be loaded");
			return;
		}
		loaded.setLevel(level);
		CompoundTag again = loaded.saveWithFullMetadata(registries);
		if (!again.equals(saved)) {
			record.put("saved", "is written differently once loaded");
			Findings.LOGGER.info("PROBE saved {} as {}, and once loaded as {}", record.get("block_entity"), saved, again);
		}
	}
}
