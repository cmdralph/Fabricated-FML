package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;

/**
 * The platform's patched classes as the generated parts take them: with what the platform changes at launch, and with
 * constructors that Mixin can work on.
 *
 * <p>Mixin runs the first values of the fields a mixin adds right after the last call in a constructor of a constructor of
 * the class or its superclass. Usually that is the call of the superclass's own. Where the platform's constructor makes
 * further objects of the class, the values would come late, or not at all if that is in a loop, so a method makes those
 * instead. One made right at the start, as the first value of a field, does no harm.
 *
 * @param getters as in {@link LaunchChanges}
 * @param asked   as in {@link LaunchChanges}
 */
public record PatchedClasses(Map<String, byte[]> files, Set<String> getters, Map<String, Set<String>> asked) {
	private static final String MAKER = "ffml$new$";

	/**
	 * @param vanilla  the game's files
	 * @param patched  the patched game's
	 * @param platform the platform jar's
	 */
	public static PatchedClasses of(Map<String, byte[]> vanilla, Map<String, byte[]> patched, Map<String, byte[]> platform) throws IOException {
		LaunchChanges launched = LaunchChanges.of(patched, platform);
		Map<String, byte[]> files = new TreeMap<>(launched.classes());
		vanilla.forEach((path, bytes) -> {
			if (path.endsWith(".class") && files.containsKey(path)) files.computeIfPresent(path, (key, own) -> withMakers(bytes, own));
		});
		return new PatchedClasses(files, launched.getters(), launched.asked());
	}

	private static byte[] withMakers(byte[] vanilla, byte[] patched) {
		ClassNode node = NestedClasses.node(patched, 0);
		if (node.methods.stream().allMatch(method -> further(node, method).isEmpty())) return patched;
		ClassNode game = NestedClasses.node(vanilla, 0);
		ClassNode expanded = NestedClasses.node(patched, ClassReader.EXPAND_FRAMES);
		List<MethodNode> makers = new ArrayList<>();
		for (MethodNode method : expanded.methods) {
			List<String> own = game.methods.stream().filter(one -> one.name.equals(method.name) && one.desc.equals(method.desc))
					.flatMap(one -> further(game, one).stream()).map(call -> call.owner + call.desc).toList();
			List<MethodInsnNode> calls = further(expanded, method);
			// What the game's constructor makes stays in it, and so does where Mixin puts the values.
			if (calls.stream().map(call -> call.owner + call.desc).toList().equals(own)) continue;
			for (MethodInsnNode call : calls) {
				MethodNode maker = maker(expanded, call, makers.size());
				replace(method, call, new MethodInsnNode(Opcodes.INVOKESTATIC, expanded.name, maker.name, maker.desc, false));
				makers.add(maker);
			}
		}
		if (makers.isEmpty()) return patched;
		expanded.methods.addAll(makers);
		ClassWriter writer = new ClassWriter(0);
		expanded.accept(writer);
		return writer.toByteArray();
	}

	/** The calls in a constructor that make further objects of its class or superclass, except in the first values of fields. */
	private static List<MethodInsnNode> further(ClassNode node, MethodNode method) {
		List<MethodInsnNode> calls = new ArrayList<>();
		if (!method.name.equals("<init>")) return calls;
		MethodInsnNode delegate = ClassShapes.superCall(method, node.superName);
		if (delegate == null) return calls;
		boolean first = true;
		for (AbstractInsnNode insn = delegate.getNext(); insn != null; insn = insn.getNext()) {
			first &= !(insn instanceof JumpInsnNode) && !(insn instanceof FrameNode);
			if (!(insn instanceof MethodInsnNode call) || !call.owner.equals(node.name) && !call.owner.equals(node.superName)) continue;
			if (!call.name.equals("<init>")) first = false;
			else if (!first) calls.add(call);
		}
		return calls;
	}

	private static MethodNode maker(ClassNode node, MethodInsnNode call, int number) {
		Type[] arguments = Type.getArgumentTypes(call.desc);
		Type made = Type.getObjectType(call.owner);
		MethodNode maker = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, MAKER + number, Type.getMethodDescriptor(made, arguments), null, null);
		maker.instructions.add(new TypeInsnNode(Opcodes.NEW, call.owner));
		maker.instructions.add(new InsnNode(Opcodes.DUP));
		int slot = 0;
		for (Type argument : arguments) {
			maker.instructions.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
			slot += argument.getSize();
		}
		maker.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, call.owner, "<init>", call.desc, false));
		maker.instructions.add(new InsnNode(Opcodes.ARETURN));
		maker.maxStack = slot + 2;
		maker.maxLocals = slot;
		return maker;
	}

	/** Leaves out the {@code new} that belongs to a call, and what the frames up to it say of the object to come. */
	private static void replace(MethodNode method, MethodInsnNode call, MethodInsnNode with) {
		int open = 0;
		AbstractInsnNode made = call.getPrevious();
		for (;; made = made.getPrevious()) {
			if (made == null) throw new IllegalStateException("No new for the call of " + call.owner + call.desc + " in " + method.name + method.desc);
			if (made instanceof MethodInsnNode inner && inner.name.equals("<init>")) open++;
			else if (made.getOpcode() == Opcodes.NEW && open-- == 0) break;
		}
		AbstractInsnNode copy = made.getNext();
		if (copy.getOpcode() != Opcodes.DUP) throw new IllegalStateException("An object that isn't kept in " + method.name + method.desc);
		Set<Object> marks = new HashSet<>();
		for (AbstractInsnNode insn = made.getPrevious(); insn != null && insn.getOpcode() < 0; insn = insn.getPrevious()) marks.add(insn);
		for (AbstractInsnNode insn = copy; insn != call; insn = insn.getNext()) {
			if (insn instanceof FrameNode frame) frame.stack = frame.stack.stream().filter(entry -> !marks.contains(entry)).toList();
		}
		method.instructions.remove(made);
		method.instructions.remove(copy);
		method.instructions.set(call, with);
	}
}
