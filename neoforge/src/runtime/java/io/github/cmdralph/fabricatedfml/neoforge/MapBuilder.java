package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Comparator;
import java.util.Map;

import com.google.common.collect.ImmutableMap;

/** A builder of a map that keeps what it is given in a map others see and change too, and builds what is there at the time. */
public final class MapBuilder<K, V> extends ImmutableMap.Builder<K, V> {
	private final Map<K, V> entries;
	private Comparator<? super V> order;

	public MapBuilder(Map<K, V> entries) {
		this.entries = entries;
	}

	@Override
	public ImmutableMap.Builder<K, V> put(K key, V value) {
		entries.put(key, value);
		return this;
	}

	@Override
	public ImmutableMap.Builder<K, V> put(Map.Entry<? extends K, ? extends V> entry) {
		return put(entry.getKey(), entry.getValue());
	}

	@Override
	public ImmutableMap.Builder<K, V> putAll(Map<? extends K, ? extends V> map) {
		return putAll(map.entrySet());
	}

	@Override
	public ImmutableMap.Builder<K, V> putAll(Iterable<? extends Map.Entry<? extends K, ? extends V>> added) {
		for (Map.Entry<? extends K, ? extends V> entry : added) put(entry);
		return this;
	}

	@Override
	public ImmutableMap.Builder<K, V> orderEntriesByValue(Comparator<? super V> order) {
		this.order = order;
		return this;
	}

	@Override
	public ImmutableMap<K, V> build() {
		if (order == null) return ImmutableMap.copyOf(entries);
		return new ImmutableMap.Builder<K, V>().orderEntriesByValue(order).putAll(entries).buildOrThrow();
	}

	@Override
	public ImmutableMap<K, V> buildOrThrow() {
		return build();
	}

	/** Of two values for a key, the map has only the later one. */
	@Override
	public ImmutableMap<K, V> buildKeepingLast() {
		return build();
	}
}
