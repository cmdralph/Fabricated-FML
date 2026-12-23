package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.translate.FileTriggers;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * What makes a mod need one method, in the words of the launch: each trigger with the features it stands for. Beyond what
 * {@link Walk} finds for a ranking, this takes what a launch must not miss, at the price of loading now and then what no
 * mod needs.
 */
final class HookTriggers {
	/** How many calls away a type test, an interface a mod implements or a game class like the mod's still counts. */
	private static final int NEAR = 2;
	private static final String BUS = "net/neoforged/bus/";
	private static final String TAG = "Lnet/minecraft/tags/TagKey;";
	/** Where the platform agrees on what each side of a connection can be sent, and hands on what arrives. */
	private static final List<String> NETWORK = List.of("net/neoforged/neoforge/network/registration/",
			"net/neoforged/neoforge/client/network/registration/");
	private static final String LISTENER = "L" + BUS + "api/SubscribeEvent;";
	/** What the game shows the player and calls back itself. */
	private static final List<String> SHOWN = List.of("net/minecraft/client/gui/screens/Screen",
			"net/minecraft/client/gui/components/AbstractWidget");

	/** The getters the platform asks at launch where the game read a field, and the files whose modifiers change what they give. */
	private static final Map<String, DataFiles> MODIFIED = Map.of(
			"net/minecraft/world/level/biome/Biome.getModifiedClimateSettings", DataFiles.BIOME_MODIFIERS,
			"net/minecraft/world/level/biome/Biome.getModifiedSpecialEffects", DataFiles.BIOME_MODIFIERS,
			"net/minecraft/world/level/biome/Biome.getModifiedEnvironmentAttributes", DataFiles.BIOME_MODIFIERS,
			"net/minecraft/world/level/levelgen/structure/Structure.getModifiedStructureSettings", DataFiles.STRUCTURE_MODIFIERS);
	/** The platform's attributes, which a data file alone can give to what has none. */
	private static final Set<String> ATTRIBUTES = Stream.of("SWIM_SPEED", "NAMETAG_DISTANCE", "CREATIVE_FLIGHT", "GLIDING_FLIGHT")
			.map(name -> "net/neoforged/neoforge/common/NeoForgeMod." + name).collect(Collectors.toUnmodifiableSet());

	/**
	 * @param triggers each with the ids of the seams it belongs to
	 * @param always   whether the method must load whatever the mods do, since what needs it can't be seen
	 * @param mixable  what a mixin into the platform marks that changes something the method calls
	 */
	record Found(Map<String, Set<String>> triggers, boolean always, Set<String> mixable) {
	}

	private final Game game;
	private final Facts facts;
	private final Walk walk;
	private final Names names;
	/** Each event of the platform with those below it. */
	private final Map<String, Set<String>> below = new TreeMap<>();
	/** The events the platform's own features listen to. */
	private final Set<String> heard = new TreeSet<>();
	/** The platform's classes that others of its classes tell an object by. */
	private final Set<String> told = new HashSet<>();
	/** By a class of the platform's, the public ones of its others that make an object of it. */
	private final Map<String, Set<String>> makers = new HashMap<>();

	HookTriggers(Game game, Facts facts, Walk walk, Names names) {
		this.game = game;
		this.facts = facts;
		this.walk = walk;
		this.names = names;
		for (String type : game.platformClasses()) {
			if (!facts.isEvent(type)) continue;
			for (String above = type; above != null; above = superEvent(above)) {
				below.computeIfAbsent(above, name -> new TreeSet<>()).add(type);
			}
		}
		for (String type : game.platformClasses()) {
			if (type.startsWith(BUS)) continue;
			for (MethodNode method : game.node(type).methods) {
				listeners(method);
				tells(type, method);
				makes(type, method);
			}
		}
	}

	/** Notes the platform's classes that a method of another tests an object for. */
	private void tells(String owner, MethodNode method) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.INSTANCEOF) {
				told(owner, type.desc);
			} else if (insn instanceof InvokeDynamicInsnNode tested && tested.name.equals("typeSwitch")) {
				for (Object label : tested.bsmArgs) {
					if (label instanceof Type type && type.getSort() == Type.OBJECT) told(owner, type.getInternalName());
				}
			}
		}
	}

	private void makes(String owner, MethodNode method) {
		if (!facts.isPublic(owner)) return;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW && type.desc.startsWith(Game.PLATFORM)
					&& !type.desc.equals(owner)) {
				makers.computeIfAbsent(type.desc, made -> new TreeSet<>()).add(owner);
			}
		}
	}

	private void told(String owner, String type) {
		if (type.startsWith(Game.PLATFORM) && !outermost(type).equals(outermost(owner))) told.add(type);
	}

	private static String outermost(String type) {
		int nested = type.indexOf('$');
		return nested < 0 ? type : type.substring(0, nested);
	}

	/** Notes the events a method of the platform's listens to: as a listener itself, or in one it makes. */
	private void listeners(MethodNode method) {
		if (method.visibleAnnotations != null && method.visibleAnnotations.stream().anyMatch(one -> one.desc.equals(LISTENER))) {
			heard(Type.getMethodType(method.desc));
		}
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof InvokeDynamicInsnNode made && made.desc.endsWith(")Ljava/util/function/Consumer;") && made.bsmArgs.length > 2
					&& made.bsmArgs[2] instanceof Type listener) {
				heard(listener);
			}
		}
	}

	private void heard(Type listener) {
		Type[] taken = listener.getArgumentTypes();
		if (taken.length == 1 && taken[0].getSort() == Type.OBJECT && facts.isEvent(taken[0].getInternalName())) heard.add(taken[0].getInternalName());
	}

	/** @return the class above an event that a mod can listen to instead; null when only the bus's own are above */
	private String superEvent(String type) {
		ClassIndex.ClassInfo info = game.after.get(type);
		String above = info == null ? null : info.superName();
		return above == null || above.startsWith(BUS) || above.startsWith("java/") ? null : above;
	}

	/**
	 * @param points the method's uses of the platform
	 * @param owner  its class in the patched game
	 */
	Found of(List<HookPoint> points, ClassNode owner, MethodNode method) {
		Map<String, Set<String>> found = new TreeMap<>();
		Set<String> mixable = new TreeSet<>();
		boolean always = false;
		for (HookPoint point : points) {
			point.hits().keySet().forEach(trigger -> add(trigger, found));
			always |= point.hits().keySet().stream().anyMatch(this::isHeard);
			always |= isForAll(point.hook()) || isTold(point.hook());
			attribute(point.hook(), found);
			for (Map.Entry<Ref, Integer> reached : walk.reached(point.hook()).entrySet()) {
				int depth = reached.getValue();
				// However far: extension methods hand on to one another, and a mod overrides or fills the last of them.
				data(reached.getKey(), found);
				extension(reached.getKey(), found);
				asked(reached.getKey(), found);
				if (depth <= NEAR) {
					overriding(reached.getKey(), found);
					implemented(reached.getKey(), found);
					mixable(reached.getKey(), mixable);
				}
				if (depth < NEAR) tested(reached.getKey(), found);
				if (depth <= 1) always |= isTag(reached.getKey());
			}
		}
		for (String type : Refs.types(owner, method, game::addedAnonymous)) type(type, found);
		modified(points, found);
		game.asked(owner, method).forEach(getter -> put(found, getter,
				"override:" + names.readable(owner.name) + "." + getter.substring(0, getter.indexOf('('))));
		for (DataFiles files : DataFiles.values()) {
			if (files.isReadIn(owner.name, method.name)) put(found, FileTriggers.PREFIX + files.trigger(), files.row());
		}
		return new Found(found, always || isSupplied(points, found.keySet()), mixable);
	}

	/**
	 * Whether a method serves every pack with nothing but what the platform and the game supply themselves: only their
	 * static final fields tell of it, such as a damage type or an attribute of the platform's own, or it goes by a static
	 * final field that the patches add to the game, such as a limit of their own. Whether a mod names such a field or not
	 * changes nothing.
	 */
	private boolean isSupplied(List<HookPoint> points, Set<String> found) {
		boolean members = points.stream().allMatch(point -> point.hits().keySet().stream()
				.allMatch(trigger -> trigger.type() == Trigger.Type.MEMBER || trigger.type() == Trigger.Type.STATE));
		// Files only add a way to load it.
		List<String> code = found.stream().filter(trigger -> !trigger.startsWith(FileTriggers.PREFIX)).toList();
		return !code.isEmpty() && members && (code.stream().allMatch(this::isConstant)
				|| points.stream().map(HookPoint::hook).anyMatch(this::isAddedConstant));
	}

	/** Whether a trigger names a static final field. */
	private boolean isConstant(String trigger) {
		int dot = trigger.indexOf('.');
		if (dot < 0 || trigger.indexOf('(') >= 0) return false;
		ClassNode owner = game.node(trigger.substring(0, dot));
		return owner != null && owner.fields.stream().anyMatch(field -> field.name.equals(trigger.substring(dot + 1)) && isFixed(field.access));
	}

	/** Whether a use of a static final field that the patches add to a game class. */
	private boolean isAddedConstant(Ref ref) {
		if (ref.opcode() != Opcodes.GETSTATIC || !game.isGame(ref.owner()) || !game.isAdded(ref)) return false;
		FieldNode field = game.field(ref.owner(), ref.name(), ref.desc());
		return field != null && isFixed(field.access);
	}

	private static boolean isFixed(int access) {
		int fixed = Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;
		return (access & fixed) == fixed;
	}

	/** A mod's mixin into the platform only runs where the hooks that call what it changes are in. */
	private void mixable(Ref ref, Set<String> mixable) {
		if (!ref.isMethod()) return;
		String declarer = game.declarer(ref);
		if (declarer == null || !declarer.startsWith(Game.PLATFORM) || declarer.startsWith(BUS)) return;
		mixable.add(Seams.MIXED + declarer);
		mixable.add(Seams.MIXED + declarer + "." + ref.name());
	}

	/**
	 * Asking a getter the modifiers change matters to mods that have modifiers, in data files or in code. That is all that
	 * tells of a hook only where it is all the hook does: anything else it does may serve a mod these don't tell of.
	 */
	private void modified(List<HookPoint> points, Map<String, Set<String>> found) {
		if (found.isEmpty() && !points.stream().allMatch(point -> MODIFIED.containsKey(key(point.hook())))) return;
		for (HookPoint point : points) {
			DataFiles files = MODIFIED.get(key(point.hook()));
			if (files == null) continue;
			put(found, FileTriggers.PREFIX + files.trigger(), files.row());
			files.readers().forEach(reader -> put(found, reader, names.api(reader, null)));
		}
	}

	private static String key(Ref ref) {
		return ref.owner() + "." + ref.name();
	}

	/** Whether it is an event that the platform listens to for a feature of its own, which may serve mods that have data files only. */
	private boolean isHeard(Trigger trigger) {
		if (trigger.type() != Trigger.Type.EVENT && trigger.type() != Trigger.Type.REGISTRATION) return false;
		if (below.getOrDefault(trigger.name(), Set.of(trigger.name())).stream().anyMatch(heard::contains)) return true;
		for (String above = superEvent(trigger.name()); above != null; above = superEvent(above)) {
			if (heard.contains(above)) return true;
		}
		return false;
	}

	/** Puts a trigger down as the launch reads it. */
	void add(Trigger trigger, Map<String, Set<String>> found) {
		switch (trigger.type()) {
			case EVENT, REGISTRATION -> event(trigger.name(), trigger.family(), found);
			case EXTENSION, OVERRIDE, CLASS -> put(found, trigger.name(), trigger.family());
			// A mod's call is matched by the name alone, but for one of a constructor.
			case MEMBER, KEY, STATE -> {
				int paren = trigger.name().indexOf('(');
				put(found, paren < 0 || trigger.isConstructor() ? trigger.name() : trigger.name().substring(0, paren), trigger.family());
			}
			case DATA -> put(found, FileTriggers.PREFIX + trigger.name(), trigger.family());
		}
	}

	private static void put(Map<String, Set<String>> found, String trigger, String family) {
		found.computeIfAbsent(trigger, name -> new TreeSet<>()).add(family);
	}

	/** The event, those below it, and those above it that a mod may listen to. */
	private void event(String type, String family, Map<String, Set<String>> found) {
		below.getOrDefault(type, Set.of(type)).forEach(one -> put(found, one, family));
		for (String above = superEvent(type); above != null; above = superEvent(above)) put(found, above, family);
	}

	/** A test or a cast: the mod's class is of that type, or it uses what is. */
	private void type(String type, Map<String, Set<String>> found) {
		if (!type.startsWith(Game.PLATFORM) || type.startsWith(BUS)) return;
		if (facts.isEvent(type)) event(type, "event:" + names.readable(Names.eventRoot(type)), found);
		else if (facts.isPublic(type) && !facts.isHolder(type)) put(found, type, names.api(type, null));
	}

	private static void attribute(Ref ref, Map<String, Set<String>> found) {
		if (ATTRIBUTES.contains(key(ref))) put(found, FileTriggers.PREFIX + DataFiles.ATTRIBUTES.trigger(), DataFiles.ATTRIBUTES.row());
	}

	/** A file of one of the kinds the platform reads can fill what a hook reads. */
	private void data(Ref ref, Map<String, Set<String>> found) {
		attribute(ref, found);
		for (DataFiles files : DataFiles.values()) {
			for (String reader : files.readers()) {
				if (!ref.owner().equals(reader) && !ref.desc().contains("L" + reader + ";")) continue;
				put(found, FileTriggers.PREFIX + files.trigger(), names.api(reader, null));
			}
		}
	}

	/**
	 * A mod's subclass of a game class with its own of an extension method, such as of an axe, behaves as that does without
	 * declaring anything: all it does is call the constructor. A mod that only uses the class does not load for that. The
	 * platform's own subclass, such as its fake player, is only there for mods: they get one from it or from what makes it.
	 */
	private void overriding(Ref ref, Map<String, Set<String>> found) {
		for (Trigger trigger : facts.of(ref)) {
			if (trigger.type() != Trigger.Type.EXTENSION) continue;
			// The first of the list is the interface itself; the rest are the game classes it is put on.
			List<String> targets = trigger.on().subList(1, trigger.on().size());
			for (String type : game.overriders(trigger.name(), targets)) {
				if (type.startsWith(Game.PLATFORM)) {
					if (!facts.isPublic(type)) continue;
					put(found, type, trigger.family());
					makers.getOrDefault(type, Set.of()).forEach(maker -> put(found, maker, trigger.family()));
				} else if ((game.after.get(type).access() & Opcodes.ACC_FINAL) == 0) put(found, type + ".<init>", trigger.family());
			}
		}
	}

	/** The types that what a hook calls tests for: a mod's class of one is treated otherwise there. */
	private void tested(Ref ref, Map<String, Set<String>> found) {
		if (!ref.isMethod()) return;
		String declarer = game.declarer(ref);
		if (declarer == null || declarer.startsWith(BUS) || facts.isEvent(declarer) || facts.isHolder(declarer)
				|| !declarer.startsWith(Game.PLATFORM) && !game.isAdded(new Ref(ref.opcode(), declarer, ref.name(), ref.desc()))) {
			return;
		}
		MethodNode method = game.method(declarer, ref.name(), ref.desc());
		if (method != null) Refs.types(game.node(declarer), method, game::addedAnonymous).forEach(type -> type(type, found));
	}

	/**
	 * Whether a use of the platform serves every mod without any of them saying so. The platform's own features send over
	 * its network, such as a menu's or an entity's extra data, so what agrees on and hands on what is sent is always
	 * needed. Its own screens and buttons are how the player gets at what mods put there.
	 */
	private boolean isForAll(Ref hook) {
		if (NETWORK.stream().anyMatch(hook.owner()::startsWith)) return true;
		return hook.isConstructor() && hook.owner().startsWith(Game.PLATFORM)
				&& SHOWN.stream().anyMatch(shown -> game.isBelow(hook.owner(), shown));
	}

	/**
	 * Whether a hook makes an object that the platform tells by its class when it gets it back from the game. It counts on
	 * every such object of the game's to be of that class, and what leads it there may name neither the class nor the hook.
	 */
	private boolean isTold(Ref hook) {
		return hook.isConstructor() && told.contains(hook.owner()) && !facts.isEvent(hook.owner());
	}

	/**
	 * An event asks what it is about for its first values as it is made, such as a block for the experience it drops. That
	 * runs a mod's override whether anything hears the event or not.
	 */
	private void asked(Ref made, Map<String, Set<String>> found) {
		if (!made.isConstructor() || !facts.isEvent(made.owner())) return;
		MethodNode constructor = game.method(made.owner(), made.name(), made.desc());
		if (constructor == null) return;
		for (Ref used : Refs.of(game.node(made.owner()), constructor, game::addedAnonymous)) {
			if (!game.leadsToPlatform(used)) continue;
			asked(used, found);
			for (Ref ref : walk.reached(used).keySet()) {
				data(ref, found);
				extension(ref, found);
			}
		}
	}

	/** A method of a mod's that overrides an extension method is run by the hooks that lead to it. */
	private void extension(Ref ref, Map<String, Set<String>> found) {
		for (Trigger trigger : facts.of(ref)) {
			if (trigger.type() == Trigger.Type.EXTENSION) add(trigger, found);
		}
	}

	/**
	 * A call on an interface of the platform may reach a mod's class, which need not name the interface in its code. A
	 * method of plain Java types alone says nothing: too many classes have one like it.
	 */
	private void implemented(Ref ref, Map<String, Set<String>> found) {
		if (!ref.isMethod() || ref.opcode() != Opcodes.INVOKEINTERFACE) return;
		String declarer = game.declarer(ref);
		if (declarer == null || !declarer.startsWith(Game.PLATFORM) || declarer.startsWith(BUS) || facts.isEvent(declarer)
				|| facts.isHolder(declarer) || !facts.isPublic(declarer) || !game.extensionTargets(declarer).isEmpty()) {
			return;
		}
		String signature = ref.name() + ref.desc();
		int hidden = Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL;
		if ((ref.desc().contains("Lnet/") || ref.desc().contains("Lcom/mojang/"))
				&& (game.after.get(declarer).methodAccess(signature) & hidden) == 0) {
			put(found, signature, names.api(declarer, null));
		}
	}

	/** A tag of the platform's: a mod fills it with a data file that no trigger can see. */
	private boolean isTag(Ref ref) {
		return ref.opcode() == Opcodes.GETSTATIC && ref.owner().startsWith(Game.PLATFORM) && ref.desc().equals(TAG);
	}
}
