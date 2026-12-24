package io.github.cmdralph.fabricatedfml.testmod;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** An entity that only carries data to the client with its spawn. */
public final class Carrier extends Entity implements IEntityAdditionalSpawnData {
	static final int NUMBER = 815;

	private static final DeferredRegister<EntityType<?>> ENTITIES =
			DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, FfmlTest.ID);
	static final RegistryObject<EntityType<Carrier>> TYPE = ENTITIES.register("carrier",
			() -> EntityType.Builder.<Carrier>of(Carrier::new, MobCategory.MISC).noSave().noSummon()
					.build(FfmlTest.ID + ":carrier"));

	int number;

	private Carrier(EntityType<Carrier> type, Level level) {
		super(type, level);
	}

	static void register(IEventBus modBus) {
		ENTITIES.register(modBus);
	}

	static void spawn(ServerPlayer player) {
		Carrier carrier = new Carrier(TYPE.get(), player.serverLevel());
		carrier.number = NUMBER;
		carrier.setPos(player.getX(), player.getY(), player.getZ());
		player.serverLevel().addFreshEntity(carrier);
	}

	static void discardAll(ServerLevel level) {
		List<? extends Carrier> carriers = level.getEntities(TYPE.get(), carrier -> true);
		carriers.forEach(Entity::discard);
	}

	@Override
	public Packet<ClientGamePacketListener> getAddEntityPacket() {
		return NetworkHooks.getEntitySpawningPacket(this);
	}

	@Override
	public void writeSpawnData(FriendlyByteBuf buffer) {
		buffer.writeInt(number);
	}

	@Override
	public void readSpawnData(FriendlyByteBuf buffer) {
		number = buffer.readInt();
	}

	@Override
	protected void defineSynchedData() {
	}

	@Override
	protected void readAdditionalSaveData(CompoundTag tag) {
	}

	@Override
	protected void addAdditionalSaveData(CompoundTag tag) {
	}
}
