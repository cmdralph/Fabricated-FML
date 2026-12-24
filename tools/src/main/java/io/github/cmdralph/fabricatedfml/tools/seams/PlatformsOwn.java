package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.translate.Seams;

/**
 * What the platform asks of the hooks by itself, as a mod does: it is there whenever a mod is. The code that runs then
 * makes objects of its own classes, and a hook that asks for what those implement has to be there for them. So has one
 * that reads what a constructor the platform adds to the game stores.
 */
final class PlatformsOwn {
	private final Game game;
	private final Set<String> seen = new HashSet<>();
	private final Deque<Runnable> open = new ArrayDeque<>();
	private final Set<String> triggers = new TreeSet<>();

	PlatformsOwn(Game game) {
		this.game = game;
	}

	/**
	 * The triggers the platform's code hits when these methods of the game run: the methods, as {@code name(args)ret}, of
	 * what it makes, with the interfaces of its own that declare them, and the constructors it adds to the game and calls.
	 */
	Set<String> triggers(Collection<Listing.Method> running) {
		for (Listing.Method part : running) {
			int desc = part.method().indexOf('(');
			enter(part.owner(), part.method().substring(0, desc), part.method().substring(desc));
		}
		while (!open.isEmpty()) open.poll().run();
		return triggers;
	}

	private void enter(String owner, String name, String desc) {
		ClassNode node = game.node(owner);
		MethodNode method = game.method(owner, name, desc);
		if (method == null || !seen.add(owner + "." + name + desc)) return;
		open.add(() -> method.instructions.forEach(insn -> read(node, insn)));
	}

	private void read(ClassNode owner, AbstractInsnNode insn) {
		if (insn instanceof MethodInsnNode call) {
			used(new Ref(call.getOpcode(), call.owner, call.name, call.desc));
		} else if (insn instanceof FieldInsnNode field) {
			begun(field.owner);
		} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
			if (dynamic.bsmArgs.length > 1 && dynamic.bsmArgs[0] instanceof Type type && type.getSort() == Type.METHOD) {
				triggers.add(dynamic.name + type.getDescriptor());
				Type made = Type.getReturnType(dynamic.desc);
				if (made.getSort() == Type.OBJECT) declared(made.getInternalName(), Set.of(dynamic.name + type.getDescriptor()));
			}
			for (Object argument : dynamic.bsmArgs) {
				if (!(argument instanceof Handle handle) || !handle.getDesc().startsWith("(")) continue;
				if (handle.getOwner().equals(owner.name)) enter(owner.name, handle.getName(), handle.getDesc());
				else used(new Ref(Opcodes.INVOKESTATIC, handle.getOwner(), handle.getName(), handle.getDesc()));
			}
		}
	}

	private void used(Ref ref) {
		String declarer = game.declarer(ref);
		if (declarer == null || game.vocabulary.isBus(declarer)) return;
		begun(declarer);
		// The game's own code isn't followed: what it does, it does without the platform too.
		if (!isPlatforms(declarer) && !game.isAdded(new Ref(ref.opcode(), declarer, ref.name(), ref.desc()))) return;
		enter(declarer, ref.name(), ref.desc());
		if (!ref.isConstructor()) return;
		if (isPlatforms(declarer)) made(declarer);
		else triggers.add(declarer + "." + ref.name() + ref.desc());
	}

	/** A class of the platform's that is used is set up first. */
	private void begun(String type) {
		if (isPlatforms(type)) enter(type, "<clinit>", "()V");
	}

	private void made(String type) {
		if (!seen.add(type)) return;
		Set<String> methods = new HashSet<>();
		for (MethodNode method : game.node(type).methods) {
			if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0 || method.name.startsWith("<")) continue;
			methods.add(method.name + method.desc);
			enter(type, method.name, method.desc);
		}
		triggers.addAll(methods);
		declared(type, methods);
	}

	/**
	 * Notes, for an object of the platform's, which of its methods an interface of the platform's declares. The signature
	 * alone tells of no hook where it has plain Java types only, and what a hook calls is marked with its interface.
	 */
	private void declared(String type, Set<String> methods) {
		Set<String> above = new HashSet<>();
		Deque<String> queue = new ArrayDeque<>(List.of(type));
		while (!queue.isEmpty()) {
			ClassNode node = game.node(queue.poll());
			if (node == null || !above.add(node.name)) continue;
			queue.addAll(node.interfaces);
			if ((node.access & Opcodes.ACC_INTERFACE) == 0 || !isPlatforms(node.name)) continue;
			for (MethodNode method : node.methods) {
				if (methods.contains(method.name + method.desc)) triggers.add(Seams.MIXED + node.name + "." + method.name);
			}
		}
	}

	private boolean isPlatforms(String type) {
		return type.startsWith(game.vocabulary.platform()) && !game.vocabulary.isBus(type);
	}
}
