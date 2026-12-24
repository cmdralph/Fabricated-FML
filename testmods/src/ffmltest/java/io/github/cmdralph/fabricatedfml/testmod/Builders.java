package io.github.cmdralph.fabricatedfml.testmod;

import io.github.cmdralph.fabricatedfml.testmod.mixin.WeightedListBuilderAccess;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

/** Ways NeoForge adds to make things of the game's own classes, and whether what is made is as asked for. */
public final class Builders {
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FfmlTest.ID);
	private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, FfmlTest.ID);

	/** A fence gate that isn't of wood. */
	private static final DeferredBlock<FenceGateBlock> GATE = BLOCKS.registerBlock("gate",
			properties -> new FenceGateBlock(properties, SoundEvents.IRON_DOOR_OPEN, SoundEvents.IRON_DOOR_CLOSE),
			() -> BlockBehaviour.Properties.ofFullCopy(Blocks.GLASS));
	private static final DeferredHolder<EntityType<?>, EntityType<Marker>> SPOT = ENTITIES.register("spot", id -> spot().build(ResourceKey.create(Registries.ENTITY_TYPE, id)));

	/** The attributes that were last combined with others, which a mixin of ours tells. */
	public static AttributeSupplier.@Nullable Builder combined;

	/** What a mixin of ours takes out of {@link #shortened} when that is built. */
	public static final Holder<Attribute> LEFT_OUT = Attributes.LUCK;
	public static AttributeSupplier.@Nullable Builder shortened;

	private Builders() {
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		ENTITIES.register(modBus);
	}

	private static EntityType.Builder<Marker> spot() {
		EntityType.Builder<Marker> builder = EntityType.Builder.<Marker>of(Marker::new, MobCategory.MISC).noSave().noSummon().setOnlyOpCanSetNbt(true);
		if (tracks()) {
			set(builder, "setTrackingRange", int.class, 11);
			set(builder, "setUpdateInterval", int.class, 7);
			set(builder, "setShouldReceiveVelocityUpdates", boolean.class, false);
		}
		return builder.clientTrackingRange(3).updateInterval(5);
	}

	/** NeoForge has these methods up to Minecraft 26.3. */
	private static boolean tracks() {
		for (var method : EntityType.Builder.class.getMethods()) {
			if (method.getName().equals("setTrackingRange")) {
				return true;
			}
		}
		return false;
	}

	private static void set(EntityType.Builder<?> builder, String method, Class<?> type, Object value) {
		try {
			EntityType.Builder.class.getMethod(method, type).invoke(builder, value);
		} catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
			throw new IllegalStateException(method + " can't be called", e);
		}
	}

	public static void check(Level level) {
		String problem = gate();
		if (problem == null) {
			problem = entity();
		}
		if (problem == null) {
			problem = attributes();
		}
		Checks.report("builders", level, problem == null ? weighted() : problem);
	}

	private static @Nullable String gate() {
		FenceGateBlock gate = GATE.get();
		if (gate.openSound != SoundEvents.IRON_DOOR_OPEN || gate.closeSound != SoundEvents.IRON_DOOR_CLOSE) {
			return "the fence gate opens with " + gate.openSound + " and closes with " + gate.closeSound;
		}
		return sounds(gate).equals(sounds(Blocks.GLASS)) && !sounds(gate).equals(sounds(Blocks.OAK_FENCE_GATE)) ? null
				: "a fence gate of glass has the sounds " + sounds(gate);
	}

	/** The sounds of a block, for which the game has another method since 26.4. */
	private static Object sounds(Block block) {
		for (String name : List.of("getSounds", "getSoundType")) {
			try {
				return BlockState.class.getMethod(name).invoke(block.defaultBlockState());
			} catch (NoSuchMethodException e) {
				// The other one.
			} catch (IllegalAccessException | InvocationTargetException e) {
				throw new IllegalStateException(name + " can't be called", e);
			}
		}
		throw new IllegalStateException("blocks have no sounds");
	}

	private static @Nullable String entity() {
		EntityType<Marker> spot = SPOT.get();
		if (!spot.onlyOpCanSetNbt()) {
			return "anyone may set the data of an entity that is for operators only";
		}
		if (sendsSpeed(spot) == tracks()) {
			return "whether the speed of the entity is sent is " + sendsSpeed(spot);
		}
		int range = tracks() ? 11 : 3;
		int interval = tracks() ? 7 : 5;
		return spot.clientTrackingRange() == range && spot.updateInterval() == interval ? null
				: "the entity is seen " + spot.clientTrackingRange() + " chunks away and updated every " + spot.updateInterval() + " ticks";
	}

	/** From Minecraft 26.3 on, NeoForge lets the builder decide what the newer of these two methods says. */
	private static boolean sendsSpeed(EntityType<?> type) {
		for (var method : EntityType.class.getMethods()) {
			if (method.getName().equals("hasUpdateInterval")) {
				try {
					return (boolean) method.invoke(type);
				} catch (IllegalAccessException | InvocationTargetException e) {
					throw new IllegalStateException("hasUpdateInterval can't be called", e);
				}
			}
		}
		return type.trackDeltas();
	}

	private static @Nullable String attributes() {
		AttributeSupplier.Builder builder = new AttributeSupplier.Builder(Mob.createMobAttributes().build());
		if (!builder.hasAttribute(Attributes.MAX_HEALTH) || builder.hasAttribute(Attributes.FLYING_SPEED)) {
			return "a copy of a mob's attributes has others than the mob";
		}
		AttributeSupplier.Builder other = AttributeSupplier.builder().add(Attributes.FLYING_SPEED, 0.5);
		builder.combine(other);
		if (combined != other) {
			return "the injection into the combining of attributes did not run";
		}
		shortened = builder.add(LEFT_OUT);
		AttributeSupplier built = builder.build();
		if (!built.hasAttribute(Attributes.MAX_HEALTH) || built.getValue(Attributes.FLYING_SPEED) != 0.5) {
			return "attributes that were combined are not all there";
		}
		return built.hasAttribute(LEFT_OUT) ? "an attribute is there that a mixin took out" : null;
	}

	@SuppressWarnings("unchecked")
	private static @Nullable String weighted() {
		WeightedList.Builder<String> builder = WeightedList.<String>builder().add("kept", 2).add("removed", 1).add("out", 3);
		builder.removeIf(entry -> entry.value().equals("removed"));
		List<Weighted<String>> entries = ((WeightedListBuilderAccess<String>) builder).ffmltest$result();
		entries.removeIf(entry -> entry.value().equals("out"));
		entries.add(new Weighted<>("in", 4));
		List<Weighted<String>> built = builder.build().unwrap();
		return built.equals(List.of(new Weighted<>("kept", 2), new Weighted<>("in", 4))) ? null : "a weighted list that was changed has " + built;
	}
}
