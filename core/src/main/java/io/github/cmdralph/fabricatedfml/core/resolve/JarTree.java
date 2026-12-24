package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;

/**
 * What the platform's lists of files hold of one jar, and of those it bundles. The order in which mods load comes from
 * these lists, which hold libraries too. A jar is equal to itself only.
 */
public final class JarTree {
	/** A jar that another bundles. Its key is worked out once, as the mods are resolved very often. */
	public static final class Bundled {
		private final NestedJar entry;
		private final JarSelection.Key key;
		private final JarTree jar;

		private Bundled(NestedJar entry, JarTree jar) {
			this.entry = entry;
			this.key = new JarSelection.Key(entry);
			this.jar = jar;
		}

		/** What the list of bundled jars says of it. */
		public NestedJar entry() {
			return entry;
		}

		JarSelection.Key key() {
			return key;
		}

		public JarTree jar() {
			return jar;
		}
	}

	private final String name;
	private final List<Mod> mods;
	private final String id;
	private final String identification;
	private final String version;
	private final boolean game;
	private final boolean last;
	private final List<Bundled> bundled;

	private JarTree(String name, List<Mod> mods, String id, String identification, String version, boolean game) {
		this(name, mods, id, identification, version, game, false, new ArrayList<>());
	}

	private JarTree(String name, List<Mod> mods, String id, String identification, String version, boolean game, boolean last,
			List<Bundled> bundled) {
		this.name = name;
		this.mods = mods;
		this.id = id;
		this.identification = identification;
		this.version = version;
		this.game = game;
		this.last = last;
		this.bundled = bundled;
	}

	/**
	 * A jar that describes mods.
	 *
	 * @param name the jar's file name
	 * @param mods at least one
	 * @param game whether the platform lists its mods, which it doesn't for one that calls itself a library
	 */
	public static JarTree of(String name, List<Mod> mods, boolean game) {
		return new JarTree(name, List.copyOf(mods), mods.get(0).id(), mods.stream().map(Mod::id).collect(Collectors.joining()), mods.get(0).version(), game);
	}

	/**
	 * A jar that describes none, which the platform knows by the name of its Java module.
	 *
	 * @param version as its manifest has it; null where it has none
	 * @param game    whether it calls itself a mod all the same
	 */
	public static JarTree library(String name, String module, String version, boolean game) {
		return new JarTree(name, List.of(), module, "library:" + module, version == null ? Environment.NO_VERSION : version, game);
	}

	/** This library, which the platform's locator tells apart from others by its file's name, as Forge's does. */
	public JarTree toldApartByFileName() {
		return new JarTree(name, mods, id, name, version, game, last, bundled);
	}

	/** This jar, which the platform's list has after all the mods, as Forge's has the libraries of the game. */
	public JarTree listedLast() {
		return new JarTree(name, mods, id, identification, version, game, true, bundled);
	}

	/** Adds a jar that this one bundles, while it is being read. */
	public void bundle(NestedJar entry, JarTree jar) {
		bundled.add(new Bundled(entry, jar));
	}

	/** The jar's file name. */
	public String name() {
		return name;
	}

	/** None for a library. */
	public List<Mod> mods() {
		return mods;
	}

	/** What the platform calls the file: its first mod's id, or else its module's name. */
	public String id() {
		return id;
	}

	/** What its locator tells two bundled jars apart by. */
	String identification() {
		return identification;
	}

	/** The first mod's, or else the jar's. */
	public String version() {
		return version;
	}

	public boolean game() {
		return game;
	}

	/** Whether the platform's list has it after all the mods. */
	boolean isListedLast() {
		return last;
	}

	/** In the order its list names them. */
	public List<Bundled> bundled() {
		return Collections.unmodifiableList(bundled);
	}
}
