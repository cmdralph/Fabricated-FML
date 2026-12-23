package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import com.google.common.collect.Iterators;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * What makes the particles of each type, by the type's name as NeoForge has it. It is the game's own table, which goes by
 * the types' numbers and which Fabric API numbers anew for each server.
 */
public final class ProvidersByName extends AbstractMap<Identifier, ParticleProvider<?>> {
	private final Int2ObjectMap<ParticleProvider<?>> byNumber;

	public ProvidersByName(Int2ObjectMap<ParticleProvider<?>> byNumber) {
		this.byNumber = byNumber;
	}

	/** @return the number of the type, or -1 when nothing of that name is registered */
	private static int number(Object name) {
		ParticleType<?> type = name instanceof Identifier id ? BuiltInRegistries.PARTICLE_TYPE.getValue(id) : null;
		return type == null ? -1 : BuiltInRegistries.PARTICLE_TYPE.getId(type);
	}

	@Override
	public ParticleProvider<?> get(Object name) {
		return byNumber.get(number(name));
	}

	@Override
	public boolean containsKey(Object name) {
		return byNumber.containsKey(number(name));
	}

	@Override
	public ParticleProvider<?> put(Identifier name, ParticleProvider<?> provider) {
		int number = number(name);
		if (number < 0) throw new IllegalArgumentException("There is no particle type " + name);
		return byNumber.put(number, provider);
	}

	@Override
	public ParticleProvider<?> remove(Object name) {
		return byNumber.remove(number(name));
	}

	@Override
	public Set<Entry<Identifier, ParticleProvider<?>>> entrySet() {
		return new AbstractSet<>() {
			@Override
			public Iterator<Entry<Identifier, ParticleProvider<?>>> iterator() {
				return Iterators.transform(byNumber.int2ObjectEntrySet().iterator(), ProvidersByName::named);
			}

			@Override
			public int size() {
				return byNumber.size();
			}
		};
	}

	private static Map.Entry<Identifier, ParticleProvider<?>> named(Int2ObjectMap.Entry<ParticleProvider<?>> entry) {
		return new Entry<>() {
			@Override
			public Identifier getKey() {
				return BuiltInRegistries.PARTICLE_TYPE.getKey(BuiltInRegistries.PARTICLE_TYPE.byId(entry.getIntKey()));
			}

			@Override
			public ParticleProvider<?> getValue() {
				return entry.getValue();
			}

			@Override
			public ParticleProvider<?> setValue(ParticleProvider<?> provider) {
				return entry.setValue(provider);
			}
		};
	}
}
