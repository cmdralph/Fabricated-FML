package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * Finds three faults of our generated hooks and additions that the game shows only when it runs them: a class they use that a
 * side doesn't have ({@link MissingClasses}), a field they add and read that nothing writes ({@link UnwrittenFields}), and
 * one of the game's that they no longer fill ({@link EmptiedFields}). All are looked for on each side that a game comes as, with what a normal Fabric install of that side has.
 *
 * <p>Arguments: the file to write, the runtime library, then the class path with the game's libraries, Fabric API and
 * whatever else the mod runs with. Before them {@code --mod <jars and folders, by commas>} names the mod's files,
 * {@code --client} and {@code --server} the two games, {@code --seams <file>} our own seams where the mod's files don't
 * have them, {@code --allow <file>} the cases that are right as they are, as {@link UnsoundList} reads them, with
 * {@code --minecraft} for their ranges, and {@code --server-bundle <jar>} and {@code --client-manifest <file>} Mojang's
 * server jar and version manifest, which say what of the class path a server doesn't have.
 */
public final class HookSoundness {
	private static final String SHAPES = "fabricated-fml/shapes.json";
	private static final String HOOKS = "fabricated-fml/hooks.json";
	/** Larger than any version manifest of Mojang's. */
	private static final int MAX_MANIFEST = 1 << 24;

	/**
	 * @param faults    each as {@code class#method, side: problem}
	 * @param unchecked what couldn't be judged
	 */
	record Result(List<String> faults, List<String> unchecked) {
	}

	/**
	 * @param serverBundle   Mojang's server jar with its libraries, or null where the class path is a server's too
	 * @param clientManifest Mojang's version manifest, or null with the bundle
	 */
	record Inputs(List<Path> mod, String seams, Path runtime, List<Path> client, List<Path> server, List<Path> classpath, Path serverBundle,
			Path clientManifest) {
	}

	/** A case on the way to a line, with the sides it is on. */
	private record Case(String place, String subject, String problem, String states) {
	}

	private HookSoundness() {
	}

	public static void main(String[] given) throws IOException, JsonException {
		LeadingOptions options = LeadingOptions.of(given,
				Set.of("mod", "seams", "client", "server", "allow", "minecraft", "server-bundle", "client-manifest"));
		Map<String, String> named = options.named();
		String[] args = options.rest();
		Inputs inputs = new Inputs(paths(named.get("mod").split(",")), named.containsKey("seams") ? Files.readString(Path.of(named.get("seams"))) : null,
				Path.of(args[1]), paths(named.get("client")), paths(named.get("server")), paths(Arrays.copyOfRange(args, 2, args.length)),
				named.containsKey("server-bundle") ? Path.of(named.get("server-bundle")) : null,
				named.containsKey("client-manifest") ? Path.of(named.get("client-manifest")) : null);
		List<String> reasons = named.containsKey("allow") ? Files.readAllLines(Path.of(named.get("allow"))) : List.of();
		Result result = find(inputs, new UnsoundList(reasons, named.get("minecraft")));
		List<String> lines = new ArrayList<>(result.faults());
		lines.add("Unchecked: " + result.unchecked().size());
		lines.addAll(result.unchecked());
		Path out = Path.of(args[0]);
		Files.createDirectories(out.toAbsolutePath().getParent());
		Files.write(out, lines, StandardCharsets.UTF_8);
		if (!result.unchecked().isEmpty()) System.out.println("Soundness of the hooks: " + result.unchecked().size() + " things unchecked, see " + out);
		if (!result.faults().isEmpty()) {
			System.err.println("The hooks or additions would fail in the game"
					+ (named.containsKey("allow") ? " (what is right as it is goes into " + named.get("allow") + ")" : "") + ":\n  "
					+ String.join("\n  ", result.faults()));
			System.exit(1);
		}
	}

	private static List<Path> paths(String... names) {
		return Arrays.stream(names).map(Path::of).toList();
	}

	static Result find(Inputs inputs, UnsoundList allowed) throws IOException, JsonException {
		try (ClassFiles own = ClassFiles.of(inputs.mod()); ClassFiles library = ClassFiles.of(List.of(inputs.runtime()));
				ClassFiles others = ClassFiles.of(inputs.classpath()); ClassFiles clients = ClassFiles.of(inputs.client());
				ClassFiles servers = ClassFiles.of(inputs.server())) {
			byte[] shapes = own.file(SHAPES);
			byte[] hooks = own.file(HOOKS);
			if (shapes == null || hooks == null) throw new IOException("The mod has no " + SHAPES + " or no " + HOOKS);
			ShippedMixins mixins = ShippedMixins.read(own, library, inputs.seams());
			GamePatches patches = new GamePatches(library.paths(), library::file, ClassShapes.parse(new String(shapes, StandardCharsets.UTF_8)));
			List<Seams.Seam> seams = new ArrayList<>(Seams.parse(new String(hooks, StandardCharsets.UTF_8)).all());
			seams.addAll(mixins.seams());
			HookStates states = new HookStates(seams, patches, library.file(GamePatches.NEEDS));
			List<ClassNode> libraryClasses = UnwrittenFields.library(library);
			Set<String> clientNames = ClassFiles.classNames(inputs.client());
			Set<String> serverNames = ClassFiles.classNames(inputs.server());
			Set<String> games = new HashSet<>(clientNames);
			games.addAll(serverNames);

			Map<Case, Set<String>> cases = new HashMap<>();
			Set<String> unchecked = new TreeSet<>();
			for (boolean isClient : new boolean[] {true, false}) {
				String side = isClient ? "client" : "server";
				ClassFiles game = isClient ? clients : servers;
				HookedCode code = HookedCode.of(game, library, patches);
				unchecked.addAll(code.unchecked());
				Set<String> certain = new TreeSet<>();
				Set<String> all = new TreeSet<>();
				for (String type : patches.hooked()) {
					if (!game.contains(type)) continue;
					states.certain(null, type).forEach(method -> certain.add(type + "#" + method));
					patches.hooks(type).forEach(method -> all.add(type + "#" + method));
				}

				Set<String> besides = ClassFiles.classNames(classpath(inputs, isClient));
				besides.addAll(ClassFiles.classNames(inputs.mod()));
				Predicate<String> present = present(library, besides, games, isClient ? clientNames : serverNames);
				for (MissingClasses.Use use : new MissingClasses(library, present).find(code)) {
					String suffix = use.isHook() && !certain.contains(use.place()) ? " [with its hook]" : "";
					note(cases, new Case(use.place(), use.subject(), use.problem(), suffix), side);
				}
				ClassBytesSource beside = library.or(own).or(others);
				List<UnwrittenFields.Mixin> merged = merged(mixins, game.or(beside), isClient, unchecked);
				for (EmptiedFields.Emptied field : code.emptied()) {
					if (merged.stream().noneMatch(mixin -> EmptiedFields.isWritten(field, mixin))) {
						note(cases, new Case(field.place(), field.subject(), field.problem(), ""), side);
					}
				}
				for (UnwrittenFields.Read read : UnwrittenFields.find(code, libraryClasses, merged, certain, all, states)) {
					note(cases, new Case(read.place(), read.subject(), read.problem(), read.states()), side);
				}
			}

			List<String> faults = new ArrayList<>();
			cases.forEach((found, sides) -> {
				if (!allowed.allows(found.place(), found.subject())) {
					faults.add(found.place() + ", " + String.join(" and ", sides) + ": " + found.problem() + found.states());
				}
			});
			faults.sort(null);
			faults.addAll(allowed.unused());
			return new Result(faults, List.copyOf(unchecked));
		}
	}

	private static void note(Map<Case, Set<String>> cases, Case found, String side) {
		cases.computeIfAbsent(found, key -> new TreeSet<>()).add(side);
	}

	/**
	 * Whether a side has a class: one of the game's only in its own game or the library, any other also in the mod, the class
	 * path or Java.
	 *
	 * @param beside the classes of the mod and the class path
	 * @param games  those of both games, which nothing beside a side's own may stand in for
	 * @param game   those of the side's game
	 */
	private static Predicate<String> present(ClassFiles library, Set<String> beside, Set<String> games, Set<String> game) {
		Map<String, Boolean> java = new HashMap<>();
		return type -> {
			if (game.contains(type) || library.contains(type)) return true;
			if (type.startsWith("net/minecraft/") || games.contains(type)) return false;
			return beside.contains(type)
					|| java.computeIfAbsent(type, name -> ClassLoader.getPlatformClassLoader().getResource(name + ".class") != null);
		};
	}

	/** The class path of a side: a server has none of the libraries that only Mojang's client comes with. */
	private static List<Path> classpath(Inputs inputs, boolean isClient) throws IOException, JsonException {
		if (isClient || inputs.serverBundle() == null) return inputs.classpath();
		Set<String> clients = new HashSet<>();
		Object libraries = Json.parseObject(Files.readString(inputs.clientManifest()), MAX_MANIFEST).get("libraries");
		for (Object library : (List<?>) libraries) clients.add(artifact(String.valueOf(((Map<?, ?>) library).get("name"))));
		try (ClassFiles bundle = ClassFiles.of(List.of(inputs.serverBundle()))) {
			byte[] list = bundle.file("META-INF/libraries.list");
			if (list == null) throw new IOException(inputs.serverBundle() + " lists no libraries: it has to be Mojang's server jar as downloaded");
			// Each line is a hash, the library's name and its path.
			for (String line : new String(list, StandardCharsets.UTF_8).split("\n")) clients.remove(artifact(line.split("\t")[1]));
		}
		List<Path> classpath = new ArrayList<>(inputs.classpath().stream().filter(path -> {
			String file = path.getFileName().toString();
			// A jar is named by its artifact and version, which may differ from the manifest's.
			return clients.stream().noneMatch(one -> file.startsWith(one + "-") && file.length() > one.length() + 1
					&& Character.isDigit(file.charAt(one.length() + 1)));
		}).toList());
		classpath.add(inputs.serverBundle());
		return classpath;
	}

	/** @param name as {@code group:artifact:version} */
	private static String artifact(String name) {
		return name.split(":")[1];
	}

	/** Our mixins of a side, each with every class it goes into. */
	private static List<UnwrittenFields.Mixin> merged(ShippedMixins mixins, ClassBytesSource world, boolean isClient, Set<String> unchecked)
			throws IOException {
		List<UnwrittenFields.Mixin> merged = new ArrayList<>();
		for (ShippedMixins.Config config : mixins.configs()) {
			for (ShippedMixins.Mixin mixin : mixins.mixins(config, isClient)) {
				Set<String> targets = new MixinTrial(mixin, world, mixins.files(config), isClient).targets();
				if (targets.isEmpty()) unchecked.add(mixin.name().replace('/', '.') + ": it names no class that is looked at");
				ClassNode node = HookedCode.node(mixin.data());
				for (String target : targets) {
					merged.add(new UnwrittenFields.Mixin(node, target, config.isAlways() ? null : config.name()));
				}
			}
		}
		return merged;
	}
}
