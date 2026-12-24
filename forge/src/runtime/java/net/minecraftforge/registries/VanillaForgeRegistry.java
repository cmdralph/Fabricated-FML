/*
 * Copyright (c) Forge Development LLC and contributors
 * The checks and messages of add, addAlias and loadIds follow ForgeRegistry in Forge (LGPL-2.1-only), and are here under the
 * GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.registries;

import java.util.AbstractCollection;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Maps;
import com.google.common.collect.SetMultimap;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import io.github.cmdralph.fabricatedfml.forge.GameRegistryView;
import io.github.cmdralph.fabricatedfml.forge.mixin.registries.MappedRegistryAccess;
import io.github.cmdralph.fabricatedfml.forge.mixin.registries.PoiTypesAccess;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.event.registry.FabricRegistry;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.registries.tags.ITagManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Forge's view of a registry that the game has: the entries, their numbers and their tags are the game's, which Fabric API
 * keeps, saves and syncs. It holds nothing of its own but what Forge can say and the game cannot: aliases, for the world's
 * list of them, and the default entries of optional tags. Forge's own and mods' registries stay {@code ForgeRegistry}.
 *
 * <p>It is one and the same object in every stage of Forge's data ({@code ACTIVE}, {@code VANILLA}, {@code FROZEN} and the
 * one a world is read into), so Forge's copying, syncing and reverting of stages have nothing to do here, and an entry is
 * never taken out again or given another number.
 */
public final class VanillaForgeRegistry<V> extends ForgeRegistry<V> {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final ResourceLocation ITEMS_BY_BLOCK = new ResourceLocation("minecraft:blocktoitemmap");
	private static final ResourceLocation BLOCK_STATES = new ResourceLocation("minecraft:blockstatetoid");
	private static final ResourceLocation STATE_POINTS = new ResourceLocation("minecraft:blockstatetopointofinteresttype");

	private final Registry<V> game;
	private final Codec<V> codec;
	private final Collection<V> values;
	private final Map<ResourceLocation, ResourceLocation> aliases = new HashMap<>();
	private final Tags<V> tags;

	/** Takes the place of Forge's constructor call in {@code RegistryManager.createRegistry}. */
	@SuppressWarnings("unchecked")
	public static <V> ForgeRegistry<V> create(RegistryManager stage, ResourceLocation name, RegistryBuilder<V> builder) {
		if (!BuiltInRegistries.REGISTRY.containsKey(name)) return new ForgeRegistry<>(stage, name, builder);
		// Without Forge's callbacks, wrapper and overrides: the game's registry does the work they are for.
		RegistryBuilder<V> bare = new RegistryBuilder<V>().setName(name).setMaxID(Integer.MAX_VALUE - 1);
		if (builder.getDefault() != null) bare.setDefaultKey(builder.getDefault());
		return new VanillaForgeRegistry<>(stage, name, bare, (Registry<V>) BuiltInRegistries.REGISTRY.get(name));
	}

	@SuppressWarnings("unchecked")
	private VanillaForgeRegistry(RegistryManager stage, ResourceLocation name, RegistryBuilder<V> builder, Registry<V> game) {
		super(stage, name, builder);
		this.game = game;
		codec = game.byNameCodec();
		tags = new Tags<>(this);
		values = new AbstractCollection<>() {
			@Override
			public Iterator<V> iterator() {
				return game.iterator();
			}

			@Override
			public int size() {
				return game.size();
			}

			@Override
			@SuppressWarnings("unchecked")
			public boolean contains(Object value) {
				return containsValue((V) value);
			}
		};
		((GameRegistryView<V>) game).ffml$view(this);
	}

	/** Null for a value that isn't registered. Looks it up without allocating. */
	private @Nullable Holder.Reference<V> referenceOf(@Nullable V value) {
		return value != null && game.wrapAsHolder(value) instanceof Holder.Reference<V> reference ? reference : null;
	}

	@Override
	int add(int id, ResourceLocation key, V value, String owner) {
		if (key == null) throw new NullPointerException("Can't use a null-name for the registry, object " + value);
		if (value == null) throw new NullPointerException("Can't add null-object to the registry, name " + key);
		V registered = getRaw(key);
		if (registered == value) {
			// Forge's remapping of a world's old name registers the entry once more.
			LOGGER.debug("Registry {}: {} is registered already under {}", getRegistryName(), value, key);
			return game.getId(value);
		}
		if (registered != null) {
			throw new IllegalArgumentException("The name " + key + " has been registered twice, for " + registered + " and " + value
					+ ". Fabricated-FML doesn't replace entries of the game's registries.");
		}
		Holder.Reference<V> taken = referenceOf(value);
		if (taken != null) {
			throw new IllegalArgumentException("The object " + value + " has been registered twice, using the names "
					+ taken.key().location() + " and " + key);
		}
		if (isLocked()) throw new IllegalStateException("The object " + value + " (name " + key + ") is being added too late.");
		Registry.register(game, key, value);
		// Forge lets the registry tell the states of a point of interest; in the game only its own registration does.
		if (value instanceof PoiType point) {
			PoiTypesAccess.ffml$registerBlockStates(BuiltInRegistries.POINT_OF_INTEREST_TYPE.wrapAsHolder(point), point.matchingStates());
		}
		return game.getId(value);
	}

	@Override
	public Iterator<V> iterator() {
		return game.iterator();
	}

	@Override
	public @NotNull Codec<V> getCodec() {
		return codec;
	}

	@Override
	public boolean containsKey(ResourceLocation key) {
		return key != null && game.containsKey(key);
	}

	@Override
	public boolean containsValue(V value) {
		return referenceOf(value) != null;
	}

	@Override
	public boolean isEmpty() {
		return game.size() == 0;
	}

	@Override
	int size() {
		return game.size();
	}

	@Override
	public V getValue(ResourceLocation key) {
		V value = getRaw(key);
		return value != null ? value : getDefault();
	}

	@Override
	public V getRaw(ResourceLocation key) {
		return containsKey(key) ? game.get(key) : null;
	}

	@Override
	V getDefault() {
		ResourceLocation key = getDefaultKey();
		return key == null ? null : game.get(key);
	}

	@Override
	public ResourceLocation getKey(V value) {
		Holder.Reference<V> reference = referenceOf(value);
		return reference != null ? reference.key().location() : getDefaultKey();
	}

	@Override
	public @NotNull Optional<ResourceKey<V>> getResourceKey(V value) {
		return Optional.ofNullable(referenceOf(value)).map(Holder.Reference::key);
	}

	@Override
	public int getID(V value) {
		V known = referenceOf(value) != null ? value : getDefault();
		return known == null ? -1 : game.getId(known);
	}

	@Override
	public int getID(ResourceLocation name) {
		return getID(getRaw(name));
	}

	@Override
	public V getValue(int id) {
		V value = game.byId(id);
		return value != null ? value : getDefault();
	}

	@Override
	public @Nullable ResourceKey<V> getKey(int id) {
		Holder.Reference<V> reference = referenceOf(getValue(id));
		return reference == null ? null : reference.key();
	}

	@Override
	public @NotNull Optional<Holder<V>> getHolder(ResourceKey<V> key) {
		return Optional.ofNullable(key == null ? null : game.getHolder(key).orElse(null));
	}

	@Override
	public @NotNull Optional<Holder<V>> getHolder(ResourceLocation location) {
		return Optional.ofNullable(getDelegate(location).orElse(null));
	}

	@Override
	public @NotNull Optional<Holder<V>> getHolder(V value) {
		return Optional.ofNullable(referenceOf(value));
	}

	@Override
	public @NotNull Set<ResourceLocation> getKeys() {
		return game.keySet();
	}

	@Override
	@NotNull
	Set<ResourceKey<V>> getResourceKeys() {
		return game.registryKeySet();
	}

	@Override
	public @NotNull Collection<V> getValues() {
		return values;
	}

	@Override
	public @NotNull Set<Map.Entry<ResourceKey<V>, V>> getEntries() {
		return game.entrySet();
	}

	/** The maps Forge keeps beside these registries are the game's own, which Fabric API fills. */
	@Override
	@SuppressWarnings("unchecked")
	public <T> T getSlaveMap(ResourceLocation name, Class<T> type) {
		if (ITEMS_BY_BLOCK.equals(name)) return (T) Item.BY_BLOCK;
		if (BLOCK_STATES.equals(name)) return (T) Block.BLOCK_STATE_REGISTRY;
		if (STATE_POINTS.equals(name)) return (T) Maps.transformValues(PoiTypesAccess.ffml$byState(), Holder::value);
		return super.getSlaveMap(name, type);
	}

	@Override
	ForgeRegistry<V> copy(RegistryManager stage) {
		return this;
	}

	@Override
	public synchronized void addAlias(ResourceLocation src, ResourceLocation dst) {
		if (src.equals(dst)) {
			LOGGER.warn("Registry {} Ignoring invalid alias: {} -> {}", getRegistryName(), src, dst);
			return;
		}
		if (dst.equals(aliases.get(src))) return;
		// A world brings its aliases when the registries are frozen already.
		MappedRegistryAccess access = (MappedRegistryAccess) game;
		boolean frozen = access.ffml$frozen();
		access.ffml$setFrozen(false);
		try {
			((FabricRegistry) game).addAlias(src, dst);
			aliases.put(src, dst);
		} catch (IllegalArgumentException e) {
			LOGGER.error("Fabricated-FML: the alias {} -> {} of registry {} is refused: {}", src, dst, getRegistryName(), e.getMessage());
		} finally {
			access.ffml$setFrozen(frozen);
		}
	}

	@Override
	public @NotNull Optional<Holder.Reference<V>> getDelegate(ResourceKey<V> key) {
		return key == null ? Optional.empty() : game.getHolder(key);
	}

	@Override
	public @NotNull Holder.Reference<V> getDelegateOrThrow(ResourceKey<V> key) {
		return getDelegate(key).orElseThrow(() -> new IllegalArgumentException("No delegate exists for key " + key));
	}

	@Override
	public @NotNull Optional<Holder.Reference<V>> getDelegate(ResourceLocation key) {
		return key == null ? Optional.empty() : game.getHolder(ResourceKey.create(getRegistryKey(), key));
	}

	@Override
	public @NotNull Holder.Reference<V> getDelegateOrThrow(ResourceLocation key) {
		return getDelegate(key).orElseThrow(() -> new IllegalArgumentException("No delegate exists for key " + key));
	}

	@Override
	public @NotNull Optional<Holder.Reference<V>> getDelegate(V value) {
		return Optional.ofNullable(referenceOf(value));
	}

	@Override
	@SuppressWarnings({"unchecked", "deprecation"})
	public @NotNull Holder.Reference<V> getDelegateOrThrow(V value) {
		Holder.Reference<V> reference = referenceOf(value);
		if (reference != null) return reference;
		// The game lets a mod make an object from what it registers later, or never: a disc from its sound, a bucket from its
		// fluid, a stack from its item. Forge's versions of those ask here and use only the delegate's value.
		if (value instanceof Item item) return (Holder.Reference<V>) item.builtInRegistryHolder();
		if (value instanceof Block block) return (Holder.Reference<V>) block.builtInRegistryHolder();
		if (value instanceof Fluid fluid) return (Holder.Reference<V>) fluid.builtInRegistryHolder();
		if (value instanceof EntityType<?> type) return (Holder.Reference<V>) type.builtInRegistryHolder();
		if (value == null) throw new IllegalArgumentException("No delegate exists for value null");
		return Holder.Reference.createIntrusive(game.holderOwner(), value);
	}

	/** Delegates are the game's own holders, which are never bound to another entry. */
	@Override
	void resetDelegates() {
	}

	@Override
	void validateKey() {
	}

	@Override
	void validateContent(ResourceLocation registryName) {
	}

	/** Forge's bake callbacks of these registries are the game's and Fabric API's work. */
	@Override
	public void bake() {
	}

	@Override
	void sync(ResourceLocation registryName, ForgeRegistry<V> from) {
	}

	/** A number that a world had for a missing entry: the game gives numbers, so none has to be kept free. */
	@Override
	void block(int id) {
	}

	@Override
	public boolean isLocked() {
		return ((MappedRegistryAccess) game).ffml$frozen();
	}

	/** Freezing is Fabric's, for all mods at once. */
	@Override
	public void freeze() {
	}

	@Override
	public void unfreeze() {
	}

	@Override
	void dump(ResourceLocation registryName) {
	}

	/** Only names are compared: a world's numbers of these registries are Fabric API's to apply. */
	@Override
	public void loadIds(Object2IntMap<ResourceLocation> ids, Map<ResourceLocation, String> overrides,
			Object2IntMap<ResourceLocation> missing, Map<ResourceLocation, IdMappingEvent.IdRemapping> remapped, ForgeRegistry<V> old,
			ResourceLocation name) {
		for (Object2IntMap.Entry<ResourceLocation> entry : ids.object2IntEntrySet()) {
			if (containsKey(entry.getKey())) continue;
			LOGGER.info("Registry {}: Found a missing id from the world {}", getRegistryName(), entry.getKey());
			missing.put(entry.getKey(), entry.getIntValue());
		}
	}

	@Override
	public Snapshot makeSnapshot() {
		Snapshot snapshot = new Snapshot();
		for (ResourceLocation key : game.keySet()) snapshot.ids.put(key, game.getId(game.get(key)));
		synchronized (this) {
			snapshot.aliases.putAll(aliases);
		}
		return snapshot;
	}

	@Override
	public ITagManager<V> tags() {
		return tags;
	}

	/** The tags to bind, with the default entries of each optional tag that no data pack defines. */
	public Map<TagKey<V>, List<Holder<V>>> withOptionalTags(Map<TagKey<V>, List<Holder<V>>> loaded) {
		return tags.withDefaults(loaded);
	}

	/** Called when the game has bound tags to the registry. */
	public void tagsBound(Map<TagKey<V>, HolderSet.Named<V>> bound) {
		onBindTags(bound, Set.of());
	}

	@Override
	void onBindTags(Map<TagKey<V>, HolderSet.Named<V>> bound, Set<TagKey<V>> defaulted) {
		tags.bind(bound, defaulted);
	}

	private static final class Tags<V> extends ForgeRegistryTagManager<V> {
		private final VanillaForgeRegistry<V> registry;
		private final SetMultimap<TagKey<V>, Supplier<V>> defaults = HashMultimap.create();

		Tags(VanillaForgeRegistry<V> registry) {
			super(registry);
			this.registry = registry;
		}

		@Override
		public synchronized void addOptionalTagDefaults(@NotNull TagKey<V> name, @NotNull Set<? extends Supplier<V>> values) {
			defaults.putAll(name, values);
		}

		synchronized Map<TagKey<V>, List<Holder<V>>> withDefaults(Map<TagKey<V>, List<Holder<V>>> loaded) {
			if (loaded.keySet().containsAll(defaults.keySet())) return loaded;
			Map<TagKey<V>, List<Holder<V>>> all = new HashMap<>(loaded);
			for (TagKey<V> name : defaults.keySet()) {
				all.computeIfAbsent(name, missing -> defaults.get(missing).stream()
						.<Holder<V>>map(value -> registry.referenceOf(value.get()))
						.filter(holder -> holder != null)
						.distinct()
						.toList());
			}
			return all;
		}
	}
}
