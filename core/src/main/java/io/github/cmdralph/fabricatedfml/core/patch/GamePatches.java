package io.github.cmdralph.fabricatedfml.core.patch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The game's classes as the platform ships them, from bytes to bytes: the hooks that are wanted, then what the platform
 * adds to the class, then its shape. Mods are checked against what this makes, and the game gets what this makes.
 */
public final class GamePatches {
	/** The files of the runtime library. */
	@FunctionalInterface
	public interface Files {
		/** @return the file, or null where there is none */
		byte[] read(String path) throws IOException;
	}

	/**
	 * Which hooks call another method than the game's code did, one the platform adds under the same name: by the game's
	 * method, as {@code class#name(args)ret}, the hooks in the same form.
	 */
	public static final String MOVED = "fabricated-fml/moved.json";

	/**
	 * What each hook relies on, as {@code class#name(args)ret}: groups of hooks in the same form, of each of which one has
	 * to be there.
	 */
	public static final String NEEDS = "fabricated-fml/needs.json";

	/**
	 * The game's methods that no code calls any more once the hooks are in, though the game's own does, and that nothing could
	 * reach but by their names: under {@code client} and {@code server}, by the method, as {@code class#name(args)ret}, the
	 * hooks in the same form that took its calls. An injector of a mixin into one would never run.
	 */
	public static final String UNCALLED = "fabricated-fml/uncalled.json";

	/** What Loader opens in the game for the platform, and the interfaces it gives the game's classes. */
	public static final String TWEAKS = "fabricated-fml/runtime.classtweaker";

	private final Collection<String> names;
	private final Files files;
	private final boolean moves;
	private final boolean needs;
	private final boolean uncalls;
	private final ClassShapes shapes;
	private final Set<String> hooked = new TreeSet<>();
	private final Set<String> membered = new TreeSet<>();
	private final Map<String, Set<String>> brought;
	private final Map<String, Map<String, String>> hidden;

	/** @param names the paths of the library's files */
	public GamePatches(Collection<String> names, Files files, ClassShapes shapes) {
		this(names, files, shapes, Map.of(), Map.of());
	}

	private GamePatches(Collection<String> names, Files files, ClassShapes shapes, Map<String, Set<String>> brought,
			Map<String, Map<String, String>> hidden) {
		this.names = names;
		this.files = files;
		this.shapes = shapes;
		this.brought = brought;
		this.hidden = hidden;
		moves = names.contains(MOVED);
		needs = names.contains(NEEDS);
		uncalls = names.contains(UNCALLED);
		for (String name : names) {
			if (!name.endsWith(ClassRecipes.SUFFIX)) continue;
			String path = name.substring(0, name.length() - ClassRecipes.SUFFIX.length());
			if (path.startsWith(ClassRecipes.HOOKS)) hooked.add(path.substring(ClassRecipes.HOOKS.length()));
			if (path.startsWith(ClassRecipes.MEMBERS)) membered.add(path.substring(ClassRecipes.MEMBERS.length()));
		}
	}

	/**
	 * @param bytes   the class: the array given where nothing changes it
	 * @param refused the wanted hooks that stay the game's, with why
	 * @param failure why the class has neither hooks nor additions, or null
	 */
	public record Patched(byte[] bytes, Map<String, String> refused, String failure) {
	}

	/** A patched class with what its methods were made from. */
	record Form(Patched patched, ClassPatcher patcher) {
	}

	/**
	 * The same without some of what the platform adds, because a mixin of a Fabric mod brings it.
	 *
	 * @param brought the added methods to leave out, by class
	 */
	public GamePatches without(Map<String, Set<String>> brought) {
		return new GamePatches(names, files, shapes, brought, hidden);
	}

	/** The same with methods of the classes' own where a mixin hides what an interface gives them, as {@link HiddenDefaults#find} says. */
	public GamePatches covering(Map<String, Map<String, String>> hidden) {
		return new GamePatches(names, files, shapes, brought, hidden);
	}

	/** What {@link #covering} was given. */
	Map<String, Map<String, String>> hidden() {
		return hidden;
	}

	/** What {@link #TWEAKS} says. */
	ClassTweaks tweaks() throws IOException {
		return names.contains(TWEAKS) ? ClassTweaks.read(new String(files.read(TWEAKS), StandardCharsets.UTF_8)) : new ClassTweaks();
	}

	/** The added methods that are left out, by class. */
	Map<String, Set<String>> brought() {
		return brought;
	}

	/** The classes that methods or fields are added to. */
	Set<String> membered() {
		return membered;
	}

	/** The methods that are added to a class. */
	Set<String> members(String type) throws IOException {
		ClassRecipes recipes = membered.contains(type) ? recipes(ClassRecipes.MEMBERS, type) : null;
		return recipes == null ? Set.of() : recipes.methods();
	}

	/** The classes that have hooks. */
	public Set<String> hooked() {
		return hooked;
	}

	/** The methods of a class that have a hook. */
	public Set<String> hooks(String type) throws IOException {
		ClassRecipes recipes = hooked.contains(type) ? recipes(ClassRecipes.HOOKS, type) : null;
		return recipes == null ? Set.of() : recipes.methods();
	}

	/** What {@link #MOVED} says. */
	Map<String, List<String>> moved() throws IOException {
		Map<String, List<String>> moved = new TreeMap<>();
		if (!moves) return moved;
		try {
			Json.parseObject(new String(files.read(MOVED), StandardCharsets.UTF_8)).forEach((method, hooks) ->
					moved.put(method, ((List<?>) hooks).stream().map(String::valueOf).toList()));
		} catch (JsonException e) {
			throw new IOException("Can't read " + MOVED, e);
		}
		return moved;
	}

	/** What {@link #UNCALLED} says for one side. */
	Map<String, List<String>> uncalled(boolean client) throws IOException {
		Map<String, List<String>> uncalled = new TreeMap<>();
		if (!uncalls) return uncalled;
		try {
			Object side = Json.parseObject(new String(files.read(UNCALLED), StandardCharsets.UTF_8)).get(client ? "client" : "server");
			if (!(side instanceof Map<?, ?> methods)) throw new IOException("Can't read " + UNCALLED + ": it says nothing of a side");
			methods.forEach((method, hooks) -> uncalled.put(String.valueOf(method), ((List<?>) hooks).stream().map(String::valueOf).toList()));
		} catch (JsonException e) {
			throw new IOException("Can't read " + UNCALLED, e);
		}
		return uncalled;
	}

	/** The file that {@link #NEEDS} names, or null where there is none. */
	byte[] needs() throws IOException {
		return needs ? files.read(NEEDS) : null;
	}

	/** The constructors that call another of their new superclass's where their hook isn't there, with that superclass. */
	Map<String, String> handedOver(String type) {
		Map<String, String> handed = new TreeMap<>();
		shapes.superCalls().getOrDefault(type, Map.of()).keySet().forEach(constructor -> handed.put(constructor, shapes.superclasses().get(type)));
		return handed;
	}

	/** The classes to patch when these have hooks that are wanted: those, and all that get additions or another shape. */
	public Set<String> classes(Set<String> wanted) {
		Set<String> classes = new TreeSet<>(membered);
		classes.addAll(shapes.superclasses().keySet());
		classes.addAll(shapes.unsealed());
		classes.addAll(shapes.concrete());
		classes.addAll(shapes.nested().keySet());
		classes.addAll(hidden.keySet());
		for (String type : wanted) {
			if (hooked.contains(type)) classes.add(type);
		}
		return classes;
	}

	/**
	 * Patches one class. It never fails on one: a class whose additions can't be applied keeps none of them and no hook,
	 * and says so.
	 *
	 * @param game   the class before any change of ours
	 * @param wanted which methods get their hook
	 */
	public Patched patch(String type, byte[] game, Predicate<String> wanted) throws IOException {
		return form(type, game, wanted, new HashMap<>()).patched();
	}

	/** @param prints as {@link ClassPatcher} takes them, for the same class of the same game */
	Form form(String type, byte[] game, Predicate<String> wanted, Map<String, String> prints) throws IOException {
		byte[] hooks = hooked.contains(type) ? files.read(ClassRecipes.HOOKS + type + ClassRecipes.SUFFIX) : null;
		byte[] members = membered.contains(type) ? files.read(ClassRecipes.MEMBERS + type + ClassRecipes.SUFFIX) : null;
		try {
			ClassNode node = read(game);
			ClassPatcher patcher = new ClassPatcher(node, prints);
			Map<String, String> refused = Map.of();
			if (hooks != null) {
				ClassRecipes recipes = ClassRecipes.read(hooks);
				if (recipes.methods().stream().anyMatch(wanted)) refused = patcher.apply(recipes, wanted);
			}
			if (members != null) {
				Set<String> left = brought.getOrDefault(type, Set.of());
				Map<String, String> missing = patcher.apply(ClassRecipes.read(members), method -> !left.contains(method));
				if (!missing.isEmpty()) return asTheGames(game, String.join("; ", new TreeMap<>(missing).values()));
			}
			boolean covered = HiddenDefaults.cover(node, hidden.getOrDefault(type, Map.of()));
			boolean shaped = shapes.apply(node);
			return new Form(new Patched(covered || shaped || patcher.changed() ? write(node) : game, refused, null), patcher);
		} catch (RuntimeException | StackOverflowError e) {
			return asTheGames(game, "it can't be patched: " + e);
		}
	}

	/** The class with its shape only. */
	private Form asTheGames(byte[] game, String failure) {
		byte[] bytes = game;
		ClassNode node = new ClassNode();
		try {
			node = read(game);
			if (shapes.apply(node)) bytes = write(node);
		} catch (RuntimeException | StackOverflowError e) {
			// Not a class that can be read: it stays as it is, and the failure says why.
		}
		return new Form(new Patched(bytes, Map.of(), failure), new ClassPatcher(node));
	}

	private static ClassNode read(byte[] data) {
		ClassNode node = new ClassNode();
		// The recipes bring their frames whole, so those of the copied code have to be read the same way.
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	private static byte[] write(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}

	private ClassRecipes recipes(String folder, String type) throws IOException {
		byte[] file = files.read(folder + type + ClassRecipes.SUFFIX);
		return file == null ? null : ClassRecipes.read(file);
	}

	/**
	 * The game with all hooks but some, each class patched when it is read.
	 *
	 * @param kept the methods that stay the game's, by class
	 */
	public ClassBytesSource over(ClassBytesSource game, Map<String, Set<String>> kept) {
		return over(game, (type, method) -> !kept.getOrDefault(type, Set.of()).contains(method));
	}

	ClassBytesSource over(ClassBytesSource game, BiPredicate<String, String> wanted) {
		return new ClassBytesSource() {
			@Override
			public byte[] read(String name) throws IOException {
				byte[] data = game.read(name);
				return data == null ? null : patch(name, data, method -> wanted.test(name, method)).bytes();
			}

			@Override
			public boolean contains(String name) throws IOException {
				return game.contains(name);
			}
		};
	}
}
