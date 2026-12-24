package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * Finds the mixins of our own, of the mod and of its runtime library, that would not apply in the game: a member that is
 * shadowed but isn't there, an injection point that is gone, a local variable that isn't to be had. Without this the game
 * says so, and only when it loads the class they go into. Each is looked at with core's check of the platform's mods'
 * mixins, on each side its config lists it for, against the game as it ships patched, in every state of the hooks that can
 * be.
 *
 * <p>Arguments: the file to write, the runtime library, then the class path with the game's libraries and Fabric API. Before
 * them {@code --mod <jars and folders, by commas>} names the mod's files, {@code --client} and {@code --server} the two
 * games, and {@code --seams <file>} our own seams where the mod's files don't have them.
 */
public final class OwnMixinCheck {
	private static final String SHAPES = "fabricated-fml/shapes.json";
	private static final String HOOKS = "fabricated-fml/hooks.json";

	/**
	 * @param faults    each as {@code mixin into target, side: problem}
	 * @param unchecked what couldn't be judged, in the same form where it is about one mixin
	 */
	record Result(List<String> faults, List<String> unchecked) {
	}

	/** What both sides are checked with. */
	private record Shared(ShippedMixins mixins, HookStates hooks, Map<String, Set<String>> faults, Map<String, Set<String>> unchecked) {
		void note(Map<String, Set<String>> into, ShippedMixins.Mixin mixin, String target, String what, String side) {
			into.computeIfAbsent(mixin.name().replace('/', '.') + " into " + target.replace('/', '.') + "\n" + what, key -> new TreeSet<>()).add(side);
		}
	}

	private OwnMixinCheck() {
	}

	public static void main(String[] given) throws IOException, JsonException {
		LeadingOptions options = LeadingOptions.of(given, Set.of("mod", "seams", "client", "server"));
		String[] args = options.rest();
		List<Path> mod = paths(options.named().get("mod").split(","));
		String seams = options.named().containsKey("seams") ? Files.readString(Path.of(options.named().get("seams"))) : null;
		Result result = find(mod, seams, Path.of(args[1]), paths(options.named().get("client")), paths(options.named().get("server")),
				paths(Arrays.copyOfRange(args, 2, args.length)));
		List<String> lines = new ArrayList<>(result.faults());
		lines.add("Unchecked: " + result.unchecked().size());
		lines.addAll(result.unchecked());
		Path out = Path.of(args[0]);
		Files.createDirectories(out.toAbsolutePath().getParent());
		Files.write(out, lines, StandardCharsets.UTF_8);
		if (!result.unchecked().isEmpty()) System.out.println("Mixins of our own: " + result.unchecked().size() + " things unchecked, see " + out);
		if (!result.faults().isEmpty()) {
			System.err.println("Mixins of our own would not apply in the game:\n  " + String.join("\n  ", result.faults()));
			System.exit(1);
		}
	}

	private static List<Path> paths(String... names) {
		return Arrays.stream(names).map(Path::of).toList();
	}

	/**
	 * @param mod     the mod's jars and folders
	 * @param seams   our own seams, or null where the mod's files have them
	 * @param runtime the runtime library
	 * @param client  the client's game, without what the platform adds
	 */
	static Result find(List<Path> mod, String seams, Path runtime, List<Path> client, List<Path> server, List<Path> classpath)
			throws IOException, JsonException {
		try (ClassFiles own = ClassFiles.of(mod); ClassFiles library = ClassFiles.of(List.of(runtime)); ClassFiles others = ClassFiles.of(classpath);
				ClassFiles clients = ClassFiles.of(client); ClassFiles servers = ClassFiles.of(server)) {
			byte[] shapes = own.file(SHAPES);
			byte[] hooks = own.file(HOOKS);
			if (shapes == null || hooks == null) throw new IOException("The mod has no " + SHAPES + " or no " + HOOKS);
			ShippedMixins mixins = ShippedMixins.read(own, library, seams);
			GamePatches patches = new GamePatches(library.paths(), library::file, ClassShapes.parse(new String(shapes, StandardCharsets.UTF_8)));
			List<Seams.Seam> all = new ArrayList<>(Seams.parse(new String(hooks, StandardCharsets.UTF_8)).all());
			all.addAll(mixins.seams());
			Shared shared = new Shared(mixins, new HookStates(all, patches, library.file(GamePatches.NEEDS)), new TreeMap<>(), new TreeMap<>());
			byte[] tweaks = library.file(GamePatches.TWEAKS);
			Set<String> games = new HashSet<>(clients.paths());
			games.addAll(servers.paths());
			for (boolean isClient : new boolean[] {true, false}) {
				ClassBytesSource beside = library.or(own).or(others);
				SideGame game = new SideGame(isClient ? clients : servers, patches,
						tweaks == null ? new ClassTweaks() : ClassTweaks.read(new String(tweaks, StandardCharsets.UTF_8)), beside, games);
				side(shared, game, beside, isClient);
			}
			Set<String> unchecked = new TreeSet<>(mixins.unchecked());
			unchecked.addAll(lines(shared.unchecked()));
			Set<String> faults = new TreeSet<>(mixins.faults());
			faults.addAll(lines(shared.faults()));
			return new Result(List.copyOf(faults), List.copyOf(unchecked));
		}
	}

	private static List<String> lines(Map<String, Set<String>> found) {
		List<String> lines = new ArrayList<>();
		found.forEach((key, sides) -> {
			String[] parts = key.split("\n", 2);
			lines.add(parts[0] + ", " + String.join(" and ", sides) + ": " + parts[1]);
		});
		return lines;
	}

	private static void side(Shared shared, SideGame game, ClassBytesSource beside, boolean isClient) throws IOException {
		for (ShippedMixins.Config config : shared.mixins().configs()) {
			for (ShippedMixins.Mixin mixin : shared.mixins().mixins(config, isClient)) {
				MixinTrial trial = new MixinTrial(mixin, beside, shared.mixins().files(config), isClient);
				// Core looks at no class of the JDK's.
				if (trial.targets().isEmpty()) shared.mixins().unchecked().add(mixin.name().replace('/', '.') + ": it names no class that is looked at");
				for (String target : trial.targets()) target(shared, game, trial, target, isClient);
			}
		}
	}

	/** Looks at one mixin in one class, in every state that the class can be in. */
	private static void target(Shared shared, SideGame game, MixinTrial trial, String target, boolean isClient) throws IOException {
		ShippedMixins.Mixin mixin = trial.mixin();
		String side = isClient ? "client" : "server";
		if (!game.has(target)) {
			// Mixin passes over a @Pseudo target; a class of a package that isn't here may be another mod's.
			boolean isUnknown = mixin.isPseudo() || !target.startsWith("net/minecraft/") && !target.startsWith("com/mojang/");
			shared.note(isUnknown ? shared.unchecked() : shared.faults(), mixin, target, "the target class is not there", side);
			return;
		}
		List<HookStates.State> states = new ArrayList<>(shared.hooks().states(mixin.config(), target));
		// The mod's own mixins are applied without a mod of the platform's too, to the game as it is.
		if (mixin.config().ofMod()) states.add(HookStates.State.PLAIN);
		Map<String, List<HookStates.State>> faults = new LinkedHashMap<>();
		Map<String, List<HookStates.State>> unchecked = new LinkedHashMap<>();
		for (HookStates.State state : states) {
			List<String> failed = new ArrayList<>();
			MixinTrial.Outcome outcome = trial.look(target, game.world(target, state, earlier(shared.mixins(), mixin, state, isClient), failed));
			outcome.faults().forEach(fault -> faults.computeIfAbsent(fault, key -> new ArrayList<>()).add(state));
			outcome.unchecked().forEach(one -> unchecked.computeIfAbsent(one, key -> new ArrayList<>()).add(state));
			for (String why : failed) unchecked.computeIfAbsent("the class is not patched: " + why, key -> new ArrayList<>()).add(state);
		}
		faults.forEach((fault, wrong) -> shared.note(shared.faults(), mixin, target, fault + HookStates.where(states, wrong), side));
		unchecked.forEach((one, wrong) -> shared.note(shared.unchecked(), mixin, target, one + HookStates.where(states, wrong), side));
	}

	/** What Mixin has applied before this one: of the configs that are always loaded, and of its own. */
	private static List<ShippedMixins.Mixin> earlier(ShippedMixins mixins, ShippedMixins.Mixin mixin, HookStates.State state, boolean isClient)
			throws IOException {
		List<ShippedMixins.Mixin> present = new ArrayList<>(mixins.always(isClient, state != HookStates.State.PLAIN));
		if (!mixin.config().isAlways()) present.addAll(mixins.mixins(mixin.config(), isClient));
		return present.stream().filter(other -> ShippedMixins.ORDER.compare(other, mixin) < 0).toList();
	}
}
