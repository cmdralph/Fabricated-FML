package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Iterator;
import java.util.Map;

import it.unimi.dsi.fastutil.ints.AbstractInt2ObjectMap;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * The game's table of what makes the particles of each type, which goes by the types' numbers. It is NeoForge's, which
 * goes by their names, with the number a type has at the time: those change with each server, and there a type that only
 * the client has may have none.
 */
public final class ProvidersByNumber extends AbstractInt2ObjectMap<ParticleProvider<?>> {
	private final Map<Identifier, ParticleProvider<?>> byName;

	public ProvidersByNumber(Map<Identifier, ParticleProvider<?>> byName) {
		this.byName = byName;
	}

	/** @return {@code null} when no type has the number */
	private static Identifier name(int number) {
		ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.byId(number);
		return type == null ? null : BuiltInRegistries.PARTICLE_TYPE.getKey(type);
	}

	/** @return -1 when the type has none */
	private static int number(Identifier name) {
		return BuiltInRegistries.PARTICLE_TYPE.getId(BuiltInRegistries.PARTICLE_TYPE.getValue(name));
	}

	@Override
	public ParticleProvider<?> get(int number) {
		return byName.get(name(number));
	}

	@Override
	public boolean containsKey(int number) {
		return byName.containsKey(name(number));
	}

	/** Nothing can be asked for a type that isn't registered, so its provider isn't kept. */
	@Override
	public ParticleProvider<?> put(int number, ParticleProvider<?> provider) {
		Identifier name = name(number);
		return name == null ? null : byName.put(name, provider);
	}

	@Override
	public ParticleProvider<?> remove(int number) {
		return byName.remove(name(number));
	}

	@Override
	public void clear() {
		byName.clear();
	}

	@Override
	public int size() {
		return (int) byName.keySet().stream().filter(name -> number(name) >= 0).count();
	}

	@Override
	public ObjectSet<Entry<ParticleProvider<?>>> int2ObjectEntrySet() {
		return new AbstractObjectSet<>() {
			@Override
			public ObjectIterator<Entry<ParticleProvider<?>>> iterator() {
				return new Entries();
			}

			@Override
			public int size() {
				return ProvidersByNumber.this.size();
			}
		};
	}

	/** Goes through the types with a number, over a copy of their names. */
	private final class Entries implements ObjectIterator<Entry<ParticleProvider<?>>> {
		private final Iterator<Identifier> names = byName.keySet().stream().filter(name -> number(name) >= 0).toList().iterator();
		private Identifier current;

		@Override
		public boolean hasNext() {
			return names.hasNext();
		}

		@Override
		public Entry<ParticleProvider<?>> next() {
			Identifier name = current = names.next();
			return new BasicEntry<>(number(name), byName.get(name)) {
				@Override
				public ParticleProvider<?> setValue(ParticleProvider<?> provider) {
					value = provider;
					return byName.put(name, provider);
				}
			};
		}

		@Override
		public void remove() {
			if (current == null) throw new IllegalStateException();
			byName.remove(current);
			current = null;
		}
	}
}
