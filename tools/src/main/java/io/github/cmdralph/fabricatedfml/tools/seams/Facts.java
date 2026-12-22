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
	private static final Pattern CLASS_IN_SIGNATURE = Pattern.compile("L([^;<>:.]+)");

	private final Game game;
	private final Names names;
	private final Map<Ref, List<Trigger>> known = new HashMap<>();
	private final Map<String, List<String>> registrations = new HashMap<>();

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
		if (ref.isConstructor() || ref.opcode() == Opcodes.INVOKESTATIC) return;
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
			if (field != null && isPublicApi(field, declarer)) constant(declarer, field, triggers);
		}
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

	/** What a class keeps in a collection of its own comes from the registration events it posts. */
	private void registry(String declarer, Ref ref, List<Trigger> triggers) {
		if (!isCollection(ref.desc())) return;
		for (String event : registrations.computeIfAbsent(declarer, this::posted)) {
			triggers.add(Trigger.of(Trigger.Type.REGISTRATION, event, event(event).family()));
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

	/** A field the patches add to a game class: a mod reaches it through the methods added with it. */
	private void state(String declarer, Ref ref, List<Trigger> triggers) {
		ClassNode node = game.node(declarer);
		String family = stateFamily(declarer, ref);
		for (MethodNode method : node.methods) {
			if ((method.access & Opcodes.ACC_PUBLIC) == 0 || (method.access & Opcodes.ACC_SYNTHETIC) != 0 || method.name.startsWith("<")
					|| game.vanillaHasMethod(declarer, method.name + method.desc)) {
				continue;
			}
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode used && used.owner.equals(declarer) && used.name.equals(ref.name()) && used.desc.equals(ref.desc())) {
					// With the descriptor: vanilla may have an overload of the name, whose callers need no hook.
					triggers.add(Trigger.of(Trigger.Type.STATE, declarer + "." + method.name + method.desc, family));
					break;
				}
			}
		}
	}

	private boolean isHolderDescriptor(String desc) {
		return desc.startsWith("L") && isHolder(desc.substring(1, desc.length() - 1));
	}

	/** Whether a class is a reference to something else, such as a registry entry or a config value. */
	boolean isHolder(String type) {
		return HOLDERS.stream().anyMatch(holder -> game.isBelow(type, holder));
	}

	private boolean isPublic(String type) {
		ClassIndex.ClassInfo info = game.after.get(type);
		return info != null && (info.access() & Opcodes.ACC_PUBLIC) != 0 && !type.contains("/internal/");
	}

	/** A public class of the platform that a mod would name to make use of what the hook does. */
	boolean isApi(String type) {
		return type.startsWith(API) && isPublic(type) && !isEvent(type) && game.extensionTargets(type).isEmpty()
				&& !isHolder(type);
	}
}
