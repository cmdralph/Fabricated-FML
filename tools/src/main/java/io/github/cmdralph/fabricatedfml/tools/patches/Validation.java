package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.patch.ClassPatcher;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.Access;
import io.github.cmdralph.fabricatedfml.tools.CopiedCode;
import io.github.cmdralph.fabricatedfml.tools.Links;
import io.github.cmdralph.fabricatedfml.tools.PlatformTweaks;
import io.github.cmdralph.fabricatedfml.tools.References;
import io.github.cmdralph.fabricatedfml.tools.Verification;

/**
 * Cooks each class as it will be at runtime, with its recipes, the added members and the changed superclass, and drops the
 * methods that wouldn't work there: what they name must be there and in reach, and the class must pass the JDK's verifier.
 * Dropping an added method can take away what another needs, so it repeats until nothing changes.
 */
final class Validation {
	private static final String PLATFORM = "net/neoforged/";
	private static final Pattern NOT_ASSIGNABLE = Pattern.compile("\\(([\\w/$]+) is not assignable from ([\\w/$]+)\\)");

	private final Games games;
	private final Map<String, Target> targets;
	/** The classes of the game as they are at runtime, without their code, for those that change. */
	private final Map<String, byte[]> headers = new ConcurrentHashMap<>();
	private final Map<String, byte[]> helperHeaders = new ConcurrentHashMap<>();
	/** What the platform's methods that hooks run lack, of those looked at in this round. */
	private final Map<String, Optional<Behind>> behind = new ConcurrentHashMap<>();
	private final Set<String> verified = ConcurrentHashMap.newKeySet();
	private ClassTweaks tweaks = new ClassTweaks();
	/** The helpers that what stays uses, each with the fields read of it. */
	private Map<String, Set<String>> helpers = new TreeMap<>();

	private ClassIndex client;
	private Verification clientVerification;
	private Verification serverVerification;

	/** Something of the game's that isn't there, and the platform's method that names it. */
	private record Behind(String missing, String through) {
	}

	/** What a check of one class found. */
	private record Found(Map<String, LeftOut> faults, ClassTweaks tweaks, Map<String, Set<String>> helpers) {
	}

	Validation(Games games, Map<String, Target> targets) {
		this.games = games;
		this.targets = targets;
	}

	/** The lines the class tweaker needs for what stays. */
	ClassTweaks tweaks() {
		return tweaks;
	}

	Map<String, Set<String>> helpers() {
		return helpers;
	}

	void run() {
		for (boolean changed = true; changed;) {
			index();
			Map<String, Found> found = new ConcurrentHashMap<>();
			targets.values().parallelStream().forEach(target -> found.put(target.name(), check(target)));
			changed = drop(found);
			if (changed) continue;
			Map<String, Found> broken = new ConcurrentHashMap<>();
			targets.values().parallelStream().forEach(target -> {
				String error = whole(target);
				if (error == null) return;
				Map<String, LeftOut> faults = new LinkedHashMap<>();
				target.methods().forEach(method -> faults.put(method, leftOut(target, method, LeftOut.Reason.WOULD_NOT_VERIFY, error)));
				broken.put(target.name(), new Found(faults, new ClassTweaks(), Map.of()));
			});
			changed = drop(broken);
			if (changed) continue;
			tweaks = new ClassTweaks();
			helpers = new TreeMap<>();
			new TreeMap<>(found).values().forEach(one -> {
				tweaks.addAll(one.tweaks());
				one.helpers().forEach((helper, fields) -> helpers.computeIfAbsent(helper, key -> new TreeSet<>()).addAll(fields));
			});
		}
	}

	private boolean drop(Map<String, Found> found) {
		boolean changed = false;
		for (Map.Entry<String, Found> entry : found.entrySet()) {
			if (entry.getValue().faults().isEmpty()) continue;
			Target target = targets.get(entry.getKey());
			entry.getValue().faults().forEach((method, fault) -> {
				target.drafts().remove(method);
				target.patch().failures().put(method, fault);
			});
			target.prune();
			headers.remove(entry.getKey());
			changed = true;
		}
		return changed;
	}

	private static LeftOut leftOut(Target target, String method, LeftOut.Reason reason, String detail) {
		return new LeftOut(target.name() + "#" + method, reason, detail);
	}

	// The game as it will be

	private void index() {
		Set<String> changing = new TreeSet<>(games.members().members().keySet());
		games.members().byHand().forEach(key -> changing.add(key.substring(0, key.indexOf('#'))));
		changing.addAll(targets.keySet());
		changing.addAll(games.shapes().superclasses().keySet());
		changing.addAll(games.shapes().unsealed());
		changing.removeIf(name -> !games.platform().vanilla.containsKey(name + ".class"));
		changing.parallelStream().forEach(name -> headers.computeIfAbsent(name, this::header));
		behind.clear();

		client = index(game(), base(), Map.of());
		clientVerification = new Verification(client);
		serverVerification = new Verification(index(dedicated(), base(), Map.of()));
	}

	private ClassTweaks base() {
		ClassTweaks base = games.platform().tweaks();
		base.addAll(games.members().tweaks());
		return base;
	}

	private ClassBytesSource game() {
		return name -> headers.containsKey(name) ? headers.get(name) : games.platform().vanilla.get(name + ".class");
	}

	/** The game as a dedicated server has it. */
	private ClassBytesSource dedicated() {
		ClassBytesSource game = game();
		return name -> !games.platform().vanilla.containsKey(name + ".class") || games.platform().onServer(name) ? game.read(name) : null;
	}

	/** @param assumed classes of libraries, each with the superclass it is taken to have */
	private ClassIndex index(ClassBytesSource game, ClassTweaks base, Map<String, String> assumed) {
		ClassBytesSource all = name -> {
			if (assumed.containsKey(name)) {
				ClassNode node = new ClassNode();
				node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, assumed.get(name), null);
				return bytes(node);
			}
			byte[] found = game.read(name);
			if (found != null) return found;
			if (name.contains(Helpers.MARK)) return helperHeader(name);
			if (games.members().addedClasses().contains(name)) return games.platform().patched.get(name + ".class");
			return games.neoforge().get(name + ".class");
		};
		return new ClassIndex(all, base, Map.of());
	}

	private byte[] header(String name) {
		ClassNode node = Games.node(games.platform().vanilla.get(name + ".class"), ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
		games.shapes().apply(node);
		Set<String> members = games.members().there(name);
		if (!members.isEmpty()) {
			ClassNode patched = Games.node(games.platform().patched.get(name + ".class"), ClassReader.SKIP_CODE);
			patched.fields.stream().filter(field -> members.contains(field.name + ":" + field.desc)).forEach(node.fields::add);
			patched.methods.stream().filter(method -> members.contains(method.name + method.desc))
					.forEach(method -> node.methods.add(new MethodNode(method.access, method.name, method.desc, method.signature, null)));
		}
		Target target = targets.get(name);
		if (target != null) {
			addFields(node, target.captured());
			Set<String> present = new TreeSet<>();
			node.methods.forEach(method -> present.add(method.name + method.desc));
			target.drafts().forEach((key, draft) -> {
				MethodNode recipe = draft.recipe();
				if (!present.contains(key)) node.methods.add(new MethodNode(recipe.access, recipe.name, recipe.desc, recipe.signature, null));
			});
		}
		return bytes(node);
	}

	/** A helper for resolving what names it; a switch table with all the fields the platform's has. */
	private byte[] helperHeader(String helper) {
		Target target = targetOf(helper);
		if (target == null) return null;
		return helperHeaders.computeIfAbsent(helper, key -> {
			Set<String> fields = target.helpers().isTableHelper(key) ? target.helpers().tableFields(key) : Set.of();
			return target.helpers().bytes(key, fields);
		});
	}

	private Target targetOf(String helper) {
		String outer = helper.substring(0, helper.indexOf(Helpers.MARK));
		for (Target target : targets.values()) {
			if (target.name().equals(outer) || target.name().startsWith(outer + "$")) return target;
		}
		return null;
	}

	private static byte[] bytes(ClassNode node) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}

	// The checks

	private Found check(Target target) {
		Map<String, LeftOut> faults = new LinkedHashMap<>();
		ClassTweaks open = new ClassTweaks();
		Map<String, Set<String>> used = new TreeMap<>();
		if (target.methods().isEmpty()) return new Found(faults, open, used);
		ClassNode cooked = target.game();
		ClassRecipes recipes = ClassRecipes.read(target.file());
		Map<String, String> refused = new ClassPatcher(cooked).apply(recipes, method -> true);
		Map<String, MethodNode> made = new LinkedHashMap<>();
		cooked.methods.forEach(method -> made.put(method.name + method.desc, method));
		for (String method : target.methods()) {
			Target.Parts parts = target.parts(method);
			LeftOut fault = null;
			if (refused.containsKey(method)) fault = leftOut(target, method, LeftOut.Reason.CANNOT_BE_WRITTEN, refused.get(method));
			else if (!parts.failed().isEmpty()) {
				LeftOut lambda = target.patch().failures().get(parts.failed().iterator().next());
				fault = leftOut(target, method, lambda.reason(), "in " + lambda.key() + ": " + lambda.detail());
			}
			// Each method has its own tweaks: one that is dropped leaves none behind.
			Access access = new Access(games.platform(), client);
			Map<String, Set<String>> own = Map.of();
			if (fault == null) {
				List<MethodNode> code = parts.keys().stream().map(made::get).toList();
				own = target.helpers().used(code);
				fault = check(target, method, code, own.keySet(), access);
			}
			if (fault != null) {
				faults.put(method, fault);
			} else {
				open.addAll(access.open);
				own.forEach((helper, fields) -> used.computeIfAbsent(helper, key -> new TreeSet<>()).addAll(fields));
			}
		}
		return new Found(faults, open, used);
	}

	private LeftOut check(Target target, String method, List<MethodNode> code, Set<String> used, Access access) {
		String copied = target.helpers().vanillaCode(used, new CopiedCode(games.platform().nest(target.name())));
		if (copied != null) return leftOut(target, method, LeftOut.Reason.VANILLA_CODE, copied);
		List<String> anonymous = used.stream().filter(helper -> !target.helpers().isTableHelper(helper)).toList();
		List<ClassNode> nodes = anonymous.stream().map(target.helpers()::anonymousClass).toList();

		List<MethodNode> all = new ArrayList<>(code);
		nodes.forEach(node -> all.addAll(node.methods));
		for (MethodNode body : all) {
			String missing = missing(body);
			if (missing != null) return leftOut(target, method, LeftOut.Reason.UNRESOLVED, missing);
			Behind lacked = behind(body);
			if (lacked != null) {
				return new LeftOut(target.name() + "#" + method, LeftOut.Reason.UNRESOLVED, lacked.missing(), lacked.through());
			}
		}
		Access.From from = access.target(target.name());
		String closed = access.refusal(from, code, Set.of());
		for (ClassNode node : nodes) {
			Access.From helper = new Access.From(node.name, from.nestHost(), node.superName);
			if (closed == null) closed = access.refusal(helper, node);
			if (closed == null) closed = access.refusal(helper, node.methods, Set.of());
		}
		if (closed != null) return leftOut(target, method, LeftOut.Reason.INACCESSIBLE, closed);

		String key = target.name() + "#" + method;
		if (verified.contains(key)) return null;
		String error = verify(target.name(), alone(target, code));
		for (String helper : anonymous) {
			if (error == null) error = verify(target.name(), target.helpers().bytes(helper, Set.of()));
		}
		for (String helper : used) {
			if (error == null && target.helpers().isTableHelper(helper)) error = verify(target.name(), helperHeader(helper));
		}
		if (error != null) return leftOut(target, method, LeftOut.Reason.WOULD_NOT_VERIFY, error);
		verified.add(key);
		return null;
	}

	/**
	 * Why a class file of a class's doesn't verify, or null. Of a library's class nothing is known here, and where the
	 * verifier needs it to be of some class it is taken to be one: the code was compiled against it.
	 *
	 * @param name the class the file is of or goes with
	 */
	private String verify(String name, byte[] file) {
		boolean dedicated = games.platform().onServer(name);
		Map<String, String> assumed = new TreeMap<>();
		Set<String> tried = new TreeSet<>();
		Verification verification = dedicated ? serverVerification : clientVerification;
		while (true) {
			String error = verification.failure(file);
			if (error == null) return null;
			Matcher needs = NOT_ASSIGNABLE.matcher(error);
			// One found to have to be an Exception after a Throwable is taken to be that; a second time round it is an error.
			if (!needs.find() || !unknown(needs.group(2)) || !tried.add(needs.group())) return error;
			assumed.put(needs.group(2), needs.group(1));
			verification = new Verification(dedicated ? index(dedicated(), base(), assumed) : index(game(), base(), assumed));
		}
	}

	/** Whether this is a class of a library of which nothing is known. */
	private boolean unknown(String name) {
		return name.indexOf('/') > 0 && !PlatformTweaks.TWEAKABLE.test(name) && !client.contains(name);
	}

	/** The first thing of the game that the code names and that isn't there, or null. */
	private String missing(MethodNode code) {
		for (References.Reference reference : References.of(code)) {
			String owner = reference.owner();
			// Only the game changes; the platform, the libraries and the JDK are as the code was compiled against.
			if (!PlatformTweaks.TWEAKABLE.test(owner)) continue;
			String name = reference.name();
			boolean method = name != null && reference.desc().startsWith("(");
			String member = name + (method ? "" : ":") + reference.desc();
			boolean found;
			if (name == null) {
				found = client.contains(owner);
			} else if (name.equals("<init>")) {
				ClassIndex.ClassInfo info = client.get(owner);
				found = info != null && info.methods().containsKey(member);
			} else {
				ClassIndex.Resolution resolution = method ? client.resolveMethod(owner, member) : client.resolveField(owner, member);
				// A supertype nothing here knows could have anything, but not what the platform added to a class of the game.
				found = resolution == ClassIndex.Resolution.FOUND || resolution == ClassIndex.Resolution.UNKNOWN && !ofTheGame(owner, member);
			}
			if (!found) return name == null ? owner : owner + "." + member;
		}
		return null;
	}

	/**
	 * What of the game's isn't there although the platform's code that a hook's runs names it: a method it calls, or a
	 * constructor with all those that make the object with it. The platform's classes are as they were compiled, and only
	 * running them would say otherwise. Null when nothing lacks.
	 */
	private Behind behind(MethodNode code) {
		for (References.Reference reference : References.of(code)) {
			if (reference.name() == null || !reference.desc().startsWith("(") || !reference.owner().startsWith(PLATFORM)) continue;
			Behind found = run(reference.owner(), reference.name() + reference.desc());
			if (found != null) return found;
		}
		return null;
	}

	private Behind run(String owner, String method) {
		String key = owner + "." + method;
		Optional<Behind> known = behind.get(key);
		if (known != null) return known.orElse(null);
		Behind found = look(owner, method);
		behind.put(key, Optional.ofNullable(found));
		return found;
	}

	private Behind look(String owner, String method) {
		byte[] file = games.neoforge().get(owner + ".class");
		if (file == null) return null;
		ClassNode node = Games.node(file, ClassReader.SKIP_FRAMES);
		MethodNode body = node.methods.stream().filter(one -> (one.name + one.desc).equals(method)).findFirst().orElse(null);
		// One it inherits from another of the platform's runs from there.
		if (body == null) return method.startsWith("<") || node.superName == null ? null : run(node.superName, method);
		String missing = missing(body);
		if (missing != null) return new Behind(missing, owner + "." + method);
		if (!method.startsWith("<init>")) return null;
		for (AbstractInsnNode insn : body.instructions) {
			if (insn instanceof MethodInsnNode call && call.name.equals("<init>")
					&& (call.owner.equals(node.superName) || call.owner.equals(owner))) {
				Behind further = run(call.owner, call.name + call.desc);
				if (further != null) return further;
			}
		}
		return null;
	}

	private boolean ofTheGame(String owner, String member) {
		String declarer = Links.declarer(games.platform().patchedGame, owner, member);
		return declarer != null && PlatformTweaks.TWEAKABLE.test(declarer);
	}

	/** A class with some of the code and nothing else that the verifier reads, so that what it refuses is in that code. */
	private byte[] alone(Target target, List<MethodNode> code) {
		ClassNode game = target.game();
		ClassNode node = new ClassNode();
		node.visit(target.patched().version, game.access, game.name, null, game.superName,
				games.platform().interfaces(game).toArray(String[]::new));
		// The verifier wants a field stored before super(...) declared.
		node.fields.addAll(game.fields);
		addFields(node, addedFields(target.name()));
		addFields(node, target.captured());
		for (MethodNode method : code) {
			MethodNode copy = new MethodNode(method.access, method.name, method.desc, null, null);
			method.accept(copy);
			node.methods.add(copy);
		}
		games.shapes().apply(node);
		return bytes(node);
	}

	private List<FieldNode> addedFields(String name) {
		Set<String> members = games.members().there(name);
		if (members.isEmpty()) return List.of();
		return Games.node(games.platform().patched.get(name + ".class"), ClassReader.SKIP_CODE).fields.stream()
				.filter(field -> members.contains(field.name + ":" + field.desc)).toList();
	}

	/** Adds what the class doesn't have yet: a variable the compiler keeps is both added member and part of a hook. */
	private static void addFields(ClassNode node, List<FieldNode> fields) {
		fields.stream().filter(field -> node.fields.stream().noneMatch(one -> one.name.equals(field.name) && one.desc.equals(field.desc)))
				.forEach(node.fields::add);
	}

	/** Why the class with all that stays doesn't verify, or null; also null when the game's own class doesn't. */
	private String whole(Target target) {
		if (target.methods().isEmpty()) return null;
		ClassNode cooked = target.game();
		new ClassPatcher(cooked).apply(ClassRecipes.read(target.file()), method -> true);
		addFields(cooked, addedFields(target.name()));
		cooked.interfaces = games.platform().interfaces(cooked);
		cooked.version = target.patched().version;
		games.shapes().apply(cooked);
		String error = verify(target.name(), bytes(cooked));
		if (error == null || verify(target.name(), target.vanilla()) != null) return null;
		return "the whole class: " + error;
	}
}
