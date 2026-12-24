package io.github.cmdralph.fabricatedfml.testmod;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.LevelCapabilityData;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * A capability of the mod's own, attached to each kind of thing that takes one: found there, saved and loaded with what
 * holds it, copied with a stack and gone when its holder is.
 */
final class CapabilityCheck {
	static final Capability<Tally> TALLY = CapabilityManager.get(new CapabilityToken<>() {
	});

	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);
	/** The one item whose stacks get the capability. */
	private static final RegistryObject<Item> FLASK = ITEMS.register("flask", () -> new Item(new Item.Properties()));

	public static final class Tally {
		int count;
	}

	private static final class Stored implements ICapabilitySerializable<CompoundTag> {
		private final Tally tally = new Tally();
		private final LazyOptional<Tally> optional = LazyOptional.of(() -> tally);

		@Override
		public <T> LazyOptional<T> getCapability(Capability<T> asked, @Nullable Direction side) {
			return TALLY.orEmpty(asked, optional);
		}

		@Override
		public CompoundTag serializeNBT() {
			CompoundTag tag = new CompoundTag();
			tag.putInt("count", tally.count);
			return tag;
		}

		@Override
		public void deserializeNBT(CompoundTag tag) {
			tally.count = tag.getInt("count");
		}
	}

	private CapabilityCheck() {
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		modBus.addListener(EventPriority.NORMAL, false, RegisterCapabilitiesEvent.class,
				event -> event.register(Tally.class));
		MinecraftForge.EVENT_BUS.addGenericListener(Entity.class, (AttachCapabilitiesEvent<Entity> event) -> {
			if (event.getObject() instanceof ArmorStand) attach(event);
		});
		MinecraftForge.EVENT_BUS.addGenericListener(ItemStack.class, (AttachCapabilitiesEvent<ItemStack> event) -> {
			if (FLASK.isPresent() && event.getObject().getItem() == FLASK.get()) attach(event);
		});
		MinecraftForge.EVENT_BUS.addGenericListener(BlockEntity.class, (AttachCapabilitiesEvent<BlockEntity> event) -> {
			if (event.getObject() instanceof BarrelBlockEntity) attach(event);
		});
		MinecraftForge.EVENT_BUS.addGenericListener(Level.class, (AttachCapabilitiesEvent<Level> event) -> attach(event));
		MinecraftForge.EVENT_BUS.addGenericListener(LevelChunk.class,
				(AttachCapabilitiesEvent<LevelChunk> event) -> attach(event));
	}

	private static void attach(AttachCapabilitiesEvent<?> event) {
		Stored stored = new Stored();
		event.addCapability(FfmlTest.id("tally"), stored);
		event.addListener(stored.optional::invalidate);
	}

	static void check(ServerLevel level, BlockPos pos) {
		Checks.run("capability", level, () -> {
			if (!TALLY.isRegistered()) return "the capability is not registered";
			if (new ItemStack(Items.STICK).getCapability(TALLY).isPresent()) return "a stick has the mod's capability";
			return Stream.of(entity(level, pos), stack(), blockEntity(level, pos), ofLevel(level), chunk(level, pos))
					.filter(Objects::nonNull).findFirst().orElse(null);
		});
	}

	private static Tally tally(ICapabilityProvider holder) {
		return holder.getCapability(TALLY).orElseThrow(
				() -> new IllegalStateException(holder.getClass().getSimpleName() + " has no capability of the mod's"));
	}

	private static @Nullable String entity(ServerLevel level, BlockPos pos) {
		ArmorStand stand = new ArmorStand(level, pos.getX(), pos.getY(), pos.getZ());
		tally(stand).count = 5;
		ArmorStand loaded = new ArmorStand(level, 0, 0, 0);
		loaded.load(stand.saveWithoutId(new CompoundTag()));
		if (tally(loaded).count != 5) return "a saved and loaded entity counts " + tally(loaded).count;
		LazyOptional<Tally> optional = stand.getCapability(TALLY);
		AtomicBoolean told = new AtomicBoolean();
		optional.addListener(gone -> told.set(true));
		stand.discard();
		return !optional.isPresent() && told.get() && !stand.getCapability(TALLY).isPresent() ? null
				: "a discarded entity's capability is there: " + optional.isPresent() + ", its listener ran: " + told.get();
	}

	private static @Nullable String stack() {
		ItemStack stack = new ItemStack(FLASK.get());
		tally(stack).count = 3;
		ItemStack copy = stack.copy();
		ItemStack loaded = ItemStack.of(stack.save(new CompoundTag()));
		tally(stack).count = 4;
		return tally(copy).count == 3 && tally(loaded).count == 3 ? null
				: "a stack that counted 3 was copied with " + tally(copy).count + " and loaded with " + tally(loaded).count;
	}

	private static @Nullable String blockEntity(ServerLevel level, BlockPos pos) {
		level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
		try {
			BlockEntity barrel = Objects.requireNonNull(level.getBlockEntity(pos));
			tally(barrel).count = 7;
			BlockEntity loaded = BlockEntity.loadStatic(pos, barrel.getBlockState(), barrel.saveWithFullMetadata());
			if (loaded == null || tally(loaded).count != 7) return "a saved and loaded block entity lost its count";
			LazyOptional<Tally> optional = barrel.getCapability(TALLY);
			level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
			return optional.isPresent() ? "a removed block entity still has its capability" : null;
		} finally {
			level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		}
	}

	/** The level's data is written as the game writes it, and read back into the level. */
	private static @Nullable String ofLevel(ServerLevel level) {
		Tally tally = tally(level);
		LevelCapabilityData data = level.getDataStorage().get(tag -> LevelCapabilityData.load(tag, null),
				LevelCapabilityData.ID);
		if (data == null) return "the level keeps no data for its capabilities";
		tally.count = 11;
		level.getDataStorage().save();
		tally.count = 0;
		File file = level.getServer().getWorldPath(LevelResource.ROOT)
				.resolve("data/" + LevelCapabilityData.ID + ".dat").toFile();
		try {
			data.read(NbtIo.readCompressed(file).getCompound("data"));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		int read = tally.count;
		tally.count = 0;
		return read == 11 ? null : "a level that counted 11 was saved and loaded with " + read;
	}

	private static @Nullable String chunk(ServerLevel level, BlockPos pos) {
		LevelChunk chunk = level.getChunkAt(pos);
		tally(chunk).count = 9;
		CompoundTag saved = ChunkSerializer.write(level, chunk);
		tally(chunk).count = 0;
		var read = ChunkSerializer.read(level, level.getPoiManager(), chunk.getPos(), saved);
		int count = read instanceof ImposterProtoChunk full ? tally(full.getWrapped()).count : -1;
		return count == 9 ? null : "a chunk that counted 9 was saved and loaded with " + count;
	}
}
