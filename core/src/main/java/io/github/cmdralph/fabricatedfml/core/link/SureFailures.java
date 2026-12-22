package io.github.cmdralph.fabricatedfml.core.link;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * What is certain to run or load. Mods are disabled for these, so a problem that some run might avoid is left out: no
 * method is followed into another, and no condition is evaluated.
 */
public final class SureFailures {
	private SureFailures() {
	}

	/**
	 * Problems that certainly hit when the platform's mod loader loads and initialises the class, and constructs it: every
	 * broken link to a supertype, its supertypes' own included but not what mixins give them, and those of {@code problems} that the static initialiser
	 * or the constructor reaches unconditionally. The loader picks one of the public constructors (of all, if none is
	 * public); where there are several, only what each of them meets counts.
	 *
	 * @param problems    what {@link LinkChecker#check} found in the class
	 * @param constructed whether the loader makes an instance; if not, the constructors don't count
	 * @throws IllegalArgumentException if the world does not hold the class
	 */
	public static List<LinkProblem> of(ClassNode entryClass, List<LinkProblem> problems, ClassIndex world, boolean constructed) {
		MemberResolver resolver = new MemberResolver(world);
		Hierarchy self = resolver.checked(entryClass.name);
		Set<LinkProblem> sure = new LinkedHashSet<>();
		for (Hierarchy.Type type : self.chain()) {
			Hierarchy hierarchy = resolver.hierarchy(type.name());
			ClassChecks.supertypes(resolver, hierarchy, sure);
			ClassChecks.finalOverrides(hierarchy, sure);
		}
		for (String each : self.interfaces().keySet()) {
			if (!self.mixedIn().contains(each)) ClassChecks.supertypes(resolver, resolver.hierarchy(each), sure);
		}

		Set<LinkProblem> known = new HashSet<>(problems);
		List<MethodNode> constructors = new ArrayList<>();
		for (MethodNode method : entryClass.methods) {
			if (method.name.equals("<clinit>")) sure.addAll(reached(resolver, self, entryClass, method, known));
			else if (constructed && method.name.equals("<init>")) constructors.add(method);
		}
		List<MethodNode> open = constructors.stream().filter(method -> (method.access & Opcodes.ACC_PUBLIC) != 0).toList();
		List<List<LinkProblem>> each = (open.isEmpty() ? constructors : open).stream()
				.map(method -> reached(resolver, self, entryClass, method, known)).toList();
		if (each.isEmpty()) return List.copyOf(sure);
		Set<LinkProblem> shared = each.get(0).stream().map(SureFailures::anywhere).collect(Collectors.toSet());
		for (List<LinkProblem> other : each) shared.retainAll(other.stream().map(SureFailures::anywhere).collect(Collectors.toSet()));
		for (LinkProblem problem : each.get(0)) {
			if (shared.contains(anywhere(problem))) sure.add(problem);
		}
		return List.copyOf(sure);
	}

	private static LinkProblem anywhere(LinkProblem problem) {
		return new LinkProblem(problem.kind(), "", problem.owner(), problem.member());
	}

	/** The known problems of a method that running it meets for certain. */
	private static List<LinkProblem> reached(MemberResolver resolver, Hierarchy self, ClassNode owner, MethodNode method,
			Set<LinkProblem> known) {
		Set<LinkProblem> found = new LinkedHashSet<>();
		CodeChecks code = new CodeChecks(resolver, self, owner.version, method.name, method.desc, found);
		AbstractInsnNode[] instructions = method.instructions.toArray();
		BitSet certain = certain(method, instructions);
		for (int i = certain.nextSetBit(0); i >= 0; i = certain.nextSetBit(i + 1)) {
			int opcode = instructions[i].getOpcode();
			// A cast or type test of null resolves nothing.
			if (opcode != Opcodes.CHECKCAST && opcode != Opcodes.INSTANCEOF) code.instruction(instructions[i]);
		}
		return found.stream().filter(known::contains).toList();
	}

	/**
	 * The instructions every successful run executes: the straight line from the start, without what a try block covers and
	 * what an exception handler can skip.
	 */
	private static BitSet certain(MethodNode method, AbstractInsnNode[] instructions) {
		BitSet line = line(method, instructions, 0).visited();
		BitSet certain = (BitSet) line.clone();
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			Fence.check();
			int start = method.instructions.indexOf(block.start);
			int end = method.instructions.indexOf(block.end);
			if (start < 0 || end < start) return new BitSet();
			Line handler = line(method, instructions, method.instructions.indexOf(block.handler));
			BitSet joined = (BitSet) handler.visited().clone();
			joined.and(line);
			int join = joined.nextSetBit(end);
			if (join < 0) {
				// A handler that only throws fails the construction anyway; one that leaves otherwise skips the rest.
				join = handler.thrower() >= 0 && !covered(method, handler.thrower()) ? end : instructions.length;
			}
			if (start < join) certain.clear(start, join);
		}
		return certain;
	}

	private static boolean covered(MethodNode method, int index) {
		return method.tryCatchBlocks.stream().anyMatch(
				block -> method.instructions.indexOf(block.start) <= index && index < method.instructions.indexOf(block.end));
	}

	/** @param thrower the {@code athrow} that ends the line, or -1 */
	private record Line(BitSet visited, int thrower) {
	}

	/** Follows the code from {@code index}, and forward {@code goto}s, to the first point where it could go two ways or leaves. */
	private static Line line(MethodNode method, AbstractInsnNode[] instructions, int index) {
		BitSet visited = new BitSet(instructions.length);
		int i = index;
		while (i >= 0 && i < instructions.length) {
			AbstractInsnNode instruction = instructions[i];
			visited.set(i);
			int opcode = instruction.getOpcode();
			if (opcode == Opcodes.GOTO) {
				int target = method.instructions.indexOf(((JumpInsnNode) instruction).label);
				if (target <= i) break;
				i = target;
				continue;
			}
			if (opcode == Opcodes.ATHROW) return new Line(visited, i);
			if (instruction instanceof JumpInsnNode || instruction instanceof TableSwitchInsnNode
					|| instruction instanceof LookupSwitchInsnNode || opcode == Opcodes.RET
					|| opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN) {
				break;
			}
			i++;
		}
		return new Line(visited, -1);
	}
}
