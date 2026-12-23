package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** What a single reference tells about how a mod can get at what it leads to. */
final class Facts {
	private static final String API = "net/neoforged/neoforge/";
	private static final String BUS = "net/neoforged/bus/";
	private static final String EVENT = BUS + "api/Event";
	private static final String MOD_BUS_EVENT = "net/neoforged/fml/event/IModBusEvent";
	/** References to something else, which mods name for whatever they hold. */
	private static final List<String> HOLDERS = List.of("net/minecraft/core/Holder", "java/util/function/Supplier");
	/** What the type of a configuration's specification, and of each value in it, starts with. */
	private static final String CONFIG_SPEC = "Lnet/neoforged/neoforge/common/ModConfigSpec";
	private static final Pattern CLASS_IN_SIGNATURE = Pattern.compile("L([^;<>:.]+)");

	private final Game game;
	private final Names names;
	private final Map<Ref, List<Trigger>> known = new HashMap<>();
	private final Map<String, List<String>> registrations = new HashMap<>();
	private final Map<String, Boolean> configs = new HashMap<>();
	/** The static fields filled by events' code; made when first asked. */
	private Map<String, Set<String>> filled;

	Facts(Game game, Names names) {
		this.game = game;
		this.names = names;
	}

	boolean isEvent(String type) {
		return type.startsWith(Game.PLATFORM) && !type.equals(EVENT) && game.isBelow(type, EVENT);
	}

	boolean isBelow(String type, String above) {
		return game.isBelow(type, above);
	}

	/** The triggers of a reference that leads to the platform, not looking into what it calls. */
	List<Trigger> of(Ref ref) {
		List<Trigger> triggers = known.get(ref);
		if (triggers != null) return triggers;
		triggers = new ArrayList<>();
		if (isEvent(ref.owner())) {
			triggers.add(event(ref.owner()));
		} else {
			String declarer = game.declarer(ref);
			if (declarer != null) {
				if (ref.isMethod()) method(ref, declarer, triggers);
				else field(ref, declarer, triggers);
			}
		}
		known.put(ref, triggers);
		return triggers;
	}

	private Trigger event(String type) {
		return Trigger.of(Trigger.Type.EVENT, type, "event:" + names.readable(Names.eventRoot(type)));
	}

	private void method(Ref ref, String declarer, List<Trigger> triggers) {
		if (ref.isConstructor()) return;
		if (ref.opcode() == Opcodes.INVOKESTATIC) {
			managed(declarer, triggers);
			return;
		}
		String extension = extensionDeclaring(declarer, ref.name() + ref.desc());
		if (extension != null) {
			if (overridable(extension, ref)) triggers.add(override(Trigger.Type.EXTENSION, extension, ref, extensionFamily(extension, ref)));
			return;
		}
		if (game.isGame(declarer)) {
			if (overridable(declarer, ref) && (game.after.get(declarer).access() & Opcodes.ACC_FINAL) == 0) {
				triggers.add(override(Trigger.Type.OVERRIDE, declarer, ref, "override:" + names.readable(declarer) + "." + ref.name()));
			}
			return;
		}
		// The type the caller holds; a game class's method may be one it inherits from the platform.
		String type = ref.owner().startsWith(Game.PLATFORM) ? ref.owner() : declarer;
		if (isApi(type)) triggers.add(Trigger.of(Trigger.Type.CLASS, type, names.api(type, null)));
	}

	private Trigger override(Trigger.Type type, String declarer, Ref ref, String family) {
		List<String> on = new ArrayList<>();
		on.add(declarer);
		on.addAll(game.extensionTargets(declarer));
		return new Trigger(type, ref.name() + ref.desc(), on, family);
	}

	/** The extension interface at or above a class that declares a method; null when none does. */
	private String extensionDeclaring(String type, String method) {
		ClassIndex.ClassInfo info = game.after.get(type);
		if (info == null) return null;
		if (!game.extensionTargets(type).isEmpty()) return info.methods().containsKey(method) ? type : null;
		for (String above : game.after.supertypes(type)) {
			String found = extensionDeclaring(above, method);
			if (found != null) return found;
		}
		return null;
	}

	private boolean overridable(String declarer, Ref ref) {
		Integer access = game.after.get(declarer).methodAccess(ref.name() + ref.desc());
		if (access == null || (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC)) != 0) return false;
		// A method vanilla has as well is one that works without any hook.
		if (game.isGame(declarer)) return !game.vanillaHasMethod(declarer, ref.name() + ref.desc());
		return game.extensionTargets(declarer).stream().noneMatch(target -> game.vanillaHasMethod(target, ref.name() + ref.desc()));
	}

	/**
	 * An extension method that only asks a method of the same name on another extension interface is one with it, as a
	 * block state's is with its block's: the family is that of the last.
	 */
	private String extensionFamily(String declarer, Ref ref) {
		Set<String> seen = new HashSet<>();
		String last = declarer;
		String desc = ref.desc();
		boolean moved = true;
		while (moved && seen.add(last + desc)) {
			moved = false;
			MethodNode method = game.method(last, ref.name(), desc);
			if (method == null) break;
			for (Ref call : Refs.of(game.node(last), method, game::addedAnonymous)) {
				if (!call.isMethod() || !call.name().equals(ref.name()) || !game.leadsToPlatform(call)) continue;
				String found = game.declarer(call);
				String other = found == null ? null : extensionDeclaring(found, call.name() + call.desc());
				if (other == null || other.equals(last)) continue;
				last = other;
				desc = call.desc();
				moved = true;
				break;
			}
		}
		return "extension:" + names.readable(last) + "." + ref.name();
	}

	private void field(Ref ref, String declarer, List<Trigger> triggers) {
		boolean isStatic = ref.opcode() == Opcodes.GETSTATIC || ref.opcode() == Opcodes.PUTSTATIC;
		if (game.isGame(declarer)) {
			state(declarer, ref, triggers);
		} else if (!isStatic) {
			// Reading a value out of a holder, such as the platform's own settings, says nothing about mods.
			if (isApi(ref.owner()) && !isHolderDescriptor(ref.desc())) {
				triggers.add(Trigger.of(Trigger.Type.CLASS, ref.owner(), names.api(ref.owner(), null)));
			}
		} else if (declarer.startsWith(API)) {
			registry(declarer, ref, triggers);
			FieldNode field = game.field(declarer, ref.name(), ref.desc());
			// The platform's own settings, and the values they hold, are no mod's need.
			if (field != null && isPublicApi(field, declarer) && !isConfig(declarer)) constant(declarer, field, triggers);
		}
	}

	/** Whether a class keeps settings: it holds a configuration specification or values of one. */
	boolean isConfig(String declarer) {
		return configs.computeIfAbsent(declarer, name -> {
			ClassNode node = game.node(name);
			return node != null && node.fields.stream().anyMatch(field -> field.desc.startsWith(CONFIG_SPEC));
		});
	}

	private boolean isPublicApi(FieldNode field, String declarer) {
		if ((field.access & Opcodes.ACC_PUBLIC) == 0 || (field.access & Opcodes.ACC_SYNTHETIC) != 0 || !isPublic(declarer) || isEvent(declarer)) {
			return false;
		}
		// Not a constant of its own class, such as an enum's, nor the plumbing every mod holds.
		return !field.desc.equals("L" + declarer + ";") && !field.desc.startsWith("L" + BUS)
				&& !field.desc.equals("Lorg/slf4j/Logger;") && !field.desc.startsWith("Lorg/apache/logging/");
	}

	/** A public static field: the mod uses it, or names the API class it holds, such as a registry's. */
	private void constant(String declarer, FieldNode field, List<Trigger> triggers) {
		Set<String> held = held(field);
		String family = held.isEmpty() ? names.api(declarer, field.name) : names.api(held.iterator().next(), null);
		// A generic field of an API type is a key to what that type does: a capability, or a registry of such things.
		// A collection of them is only a list of values.
		boolean key = field.signature != null && !held.isEmpty() && !isCollection(field.desc);
		Trigger.Type type = key ? Trigger.Type.KEY : Trigger.Type.MEMBER;
		triggers.add(Trigger.of(type, declarer + "." + field.name, family));
		for (String one : held) triggers.add(Trigger.of(Trigger.Type.CLASS, one, names.api(one, null)));
	}

	/** The API classes a field's type names. */
	private Set<String> held(FieldNode field) {
		Set<String> held = new TreeSet<>();
		Matcher matcher = CLASS_IN_SIGNATURE.matcher(field.signature != null ? field.signature : field.desc);
		while (matcher.find()) {
			if (isApi(matcher.group(1))) held.add(matcher.group(1));
		}
		return held;
	}

	/**
	 * What a class keeps in a collection of its own comes from the registration events it posts; what it keeps in any field
	 * also from the events made where the field is set, and from those whose own code fills it.
	 */
	private void registry(String declarer, Ref ref, List<Trigger> triggers) {
		Set<String> events = new TreeSet<>(filledBy().getOrDefault(declarer + "." + ref.name() + ":" + ref.desc(), Set.of()));
		events.addAll(setting(declarer, ref));
		if (isCollection(ref.desc())) events.addAll(registrations.computeIfAbsent(declarer, this::posted));
		for (String event : events) triggers.add(Trigger.of(Trigger.Type.REGISTRATION, event, event(event).family()));
		if (isCollection(ref.desc()) && isPublic(declarer)) registering(declarer, ref, triggers);
	}

	/**
	 * A class that posts one registration event is the manager of what it registers: a call to it asks what mods put in. One
	 * that posts other events as well is only where events are posted, unless it keeps what is registered.
	 */
	private void managed(String declarer, List<Trigger> triggers) {
		if (!declarer.startsWith(API) || isEvent(declarer)) return;
		List<String> events = registrations.computeIfAbsent(declarer, this::posted);
		if (events.size() == 1 && (keeps(declarer) || postsOnly(declarer, events.getFirst()))) {
			triggers.add(Trigger.of(Trigger.Type.REGISTRATION, events.getFirst(), event(events.getFirst()).family()));
		}
	}

	private boolean keeps(String type) {
		return game.node(type).fields.stream().anyMatch(field -> isCollection(field.desc));
	}

	private boolean postsOnly(String type, String event) {
		for (MethodNode method : game.node(type).methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof TypeInsnNode created && created.getOpcode() == Opcodes.NEW && isEvent(created.desc)
						&& !created.desc.equals(event)) {
					return false;
				}
			}
		}
		return true;
	}

	/** The events made by the methods of a class that set or fill a field. */
	private Set<String> setting(String declarer, Ref ref) {
		Set<String> events = new TreeSet<>();
		for (MethodNode method : game.node(declarer).methods) {
			Set<String> made = new TreeSet<>();
			boolean sets = false;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof TypeInsnNode created && created.getOpcode() == Opcodes.NEW && isEvent(created.desc)) {
					made.add(created.desc);
				} else if (insn instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTSTATIC && put.owner.equals(declarer)
						&& put.name.equals(ref.name()) && !method.name.equals("<clinit>")) {
					sets = true;
				}
			}
			if (!made.isEmpty() && (sets || changes(declarer, method, declarer, ref))) events.addAll(made);
		}
		return events;
	}

	private boolean changes(String owner, MethodNode method, String declarer, Ref ref) {
		return Mutations.of(owner, method, game::isMutable, this::isEvent).contains(declarer + "." + ref.name() + ":" + ref.desc());
	}

	/** The static fields that the code of an event, or what it calls, fills, each with the events. */
	private Map<String, Set<String>> filledBy() {
		if (filled != null) return filled;
		filled = new HashMap<>();
		for (String type : game.platformClasses()) {
			if (!isEvent(type)) continue;
			ClassNode node = game.node(type);
			for (MethodNode method : node.methods) {
				fill(type, type, method);
				for (Ref call : Refs.of(node, method, game::addedAnonymous)) {
					String declarer = call.isMethod() && call.owner().startsWith(Game.PLATFORM) ? game.declarer(call) : null;
					if (declarer == null || declarer.startsWith(BUS) || isEvent(declarer)) continue;
					MethodNode called = game.method(declarer, call.name(), call.desc());
					if (called != null) fill(type, declarer, called);
				}
			}
		}
		return filled;
	}

	private void fill(String event, String owner, MethodNode method) {
		for (String field : Mutations.of(owner, method, game::isMutable, one -> false)) {
			filled.computeIfAbsent(field, key -> new TreeSet<>()).add(event);
		}
	}

	/** A public method that changes the collection is how a mod puts its own there, without an event. */
	private void registering(String declarer, Ref ref, List<Trigger> triggers) {
		ClassNode node = game.node(declarer);
		for (MethodNode method : node.methods) {
			if ((method.access & Opcodes.ACC_PUBLIC) == 0 || (method.access & Opcodes.ACC_SYNTHETIC) != 0 || method.name.startsWith("<")) {
				continue;
			}
			if (changes(declarer, method, declarer, ref)) {
				triggers.add(Trigger.of(Trigger.Type.MEMBER, declarer + "." + method.name + method.desc, names.api(declarer, null)));
			}
		}
	}

	private boolean isCollection(String desc) {
		if (!desc.startsWith("L")) return false;
		String type = desc.substring(1, desc.length() - 1);
		return game.isBelow(type, "java/util/Map") || game.isBelow(type, "java/util/Collection")
				|| type.startsWith("it/unimi/dsi/fastutil/") || type.startsWith("com/google/common/collect/");
	}

	private List<String> posted(String type) {
		Set<String> events = new TreeSet<>();
		ClassNode node = game.node(type);
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof TypeInsnNode created && created.getOpcode() == Opcodes.NEW && isEvent(created.desc)
						&& game.isBelow(created.desc, MOD_BUS_EVENT)) {
					events.add(created.desc);
				}
			}
		}
		return List.copyOf(events);
	}

	/** The feature of the first API class a field holds; else the field itself. */
	private String stateFamily(String declarer, Ref ref) {
		FieldNode field = game.field(declarer, ref.name(), ref.desc());
		Set<String> held = field == null ? Set.of() : held(field);
		return held.isEmpty() ? "member:" + names.readable(declarer) + "." + ref.name() : names.api(held.iterator().next(), null);
	}

	/** A field the patches add to a game class: a mod reaches it directly, or through the methods added with it. */
	private void state(String declarer, Ref ref, List<Trigger> triggers) {
		ClassNode node = game.node(declarer);
		String family = stateFamily(declarer, ref);
		int visible = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED;
		FieldNode field = game.field(declarer, ref.name(), ref.desc());
		// A vanilla field the patches only retyped or widened isn't one a mod has to name for a hook.
		if (field != null && (field.access & visible) != 0 && game.isAdded(ref)) {
			triggers.add(Trigger.of(Trigger.Type.STATE, declarer + "." + field.name, family));
		}
		for (MethodNode method : node.methods) {
			if ((method.access & visible) == 0 || (method.access & Opcodes.ACC_SYNTHETIC) != 0
					|| game.vanillaHasMethod(declarer, method.name + method.desc)) {
				continue;
			}
			// With the descriptor: vanilla may have an overload of the name, whose callers need no hook.
			if (touches(node, method, ref)) triggers.add(Trigger.of(Trigger.Type.STATE, declarer + "." + method.name + method.desc, family));
		}
	}

	/** Whether a method that the patches add has to do with a field of its class: a constructor also through one it hands on to. */
	private boolean touches(ClassNode node, MethodNode method, Ref field) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode used && used.owner.equals(node.name) && used.name.equals(field.name()) && used.desc.equals(field.desc())) {
				return true;
			}
			if (!(insn instanceof MethodInsnNode call) || !method.name.equals("<init>") || !call.name.equals("<init>")
					|| !call.owner.equals(node.name) || game.vanillaHasMethod(node.name, call.name + call.desc)) {
				continue;
			}
			// No circle: the compiler refuses constructors that hand on to one another.
			if (touches(node, game.method(node.name, call.name, call.desc), field)) return true;
		}
		return false;
	}

	private boolean isHolderDescriptor(String desc) {
		return desc.startsWith("L") && isHolder(desc.substring(1, desc.length() - 1));
	}

	/** Whether a class is a reference to something else, such as a registry entry or a config value. */
	boolean isHolder(String type) {
		return HOLDERS.stream().anyMatch(holder -> game.isBelow(type, holder));
	}

	boolean isPublic(String type) {
		ClassIndex.ClassInfo info = game.after.get(type);
		return info != null && (info.access() & Opcodes.ACC_PUBLIC) != 0 && !type.contains("/internal/");
	}

	/** A public class of the platform that a mod would name to make use of what the hook does. */
	boolean isApi(String type) {
		return type.startsWith(API) && isPublic(type) && !isEvent(type) && game.extensionTargets(type).isEmpty()
				&& !isHolder(type);
	}
}
