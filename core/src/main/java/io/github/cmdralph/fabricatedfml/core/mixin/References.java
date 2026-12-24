package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What the strings in a jar's mixin annotations stand for, by the refmaps that its configs name. A Forge mod writes them as
 * Mojang names things, which are the keys, and only what a refmap gives for them is the game's. So whatever reads an
 * annotation asks here, as the check of a mixin asks the refmap of its config.
 */
public final class References {
	/** Where no refmap says anything: a string stands for itself. */
	public static final References NONE = new References(Refmap.NONE);
	/** Bytes of configs and refmaps read for one jar: any number of configs may name large ones. */
	private static final long READING = 128L << 20;

	private final Refmap refmap;

	private References(Refmap refmap) {
		this.refmap = refmap;
	}

	/**
	 * A config or refmap that can't be read counts as nothing, which the check of the mixins reports.
	 *
	 * @param configs   the names of the configs that will be applied
	 * @param resources the jar's files by name; {@code null} where absent
	 */
	public static References of(Collection<String> configs, Function<String, byte[]> resources) {
		Budget reading = new Budget(READING);
		List<Refmap> refmaps = new ArrayList<>();
		try {
			Set<String> names = new LinkedHashSet<>();
			for (String config : configs) {
				byte[] data = resources.apply(config);
				if (data == null) continue;
				reading.spend(data.length);
				try {
					names.add(MixinConfig.parse(data).refmapName());
				} catch (JsonException | RuntimeException | StackOverflowError e) {
					// Its own check says so.
				}
			}
			for (String name : names) {
				byte[] data = resources.apply(name);
				if (data == null) continue;
				reading.spend(data.length);
				try {
					refmaps.add(Refmap.parse(data));
				} catch (JsonException | RuntimeException | StackOverflowError e) {
					// Its config's check says so.
				}
			}
		} catch (Budget.Exhausted e) {
			// The check of the mixins reads as much for each config and says that it is too much.
		}
		return refmaps.isEmpty() ? NONE : new References(Refmap.all(refmaps));
	}

	/** What {@code written}, in the mixin class of this internal name, stands for. */
	public String resolve(String mixin, String written) {
		return refmap.resolve(mixin, written);
	}
}
