package io.github.cmdralph.fabricatedfml.core.forge;

import java.util.ArrayDeque;
import java.util.Deque;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Gives each subclass of {@code CapabilityToken} a {@code getType()} that names its type argument, by which Forge finds a
 * capability without loading that class. Ported from Forge's {@code CapabilityTokenSubclass} (see NOTICE).
 */
final class CapabilityTokens implements ClassPass {
	private static final String TOKEN = "net/minecraftforge/common/capabilities/CapabilityToken";
	private static final String METHOD = "getType";
	private static final String DESCRIPTOR = "()Ljava/lang/String;";
	/** ASM reads nested type arguments by recursion, one call for each few characters; real signatures have some hundred. */
	private static final int MAX_SIGNATURE = 4096;

	@Override
	public boolean handles(String name, Side side) {
		return !name.startsWith("net/minecraft/") && !name.startsWith("com/mojang/");
	}

	@Override
	public boolean apply(ClassNode type, Side side, Names.Supertypes supertypes) throws RefusedClassException {
		if (TOKEN.equals(type.name)) return open(type);
		if (!TOKEN.equals(type.superName)) return false;
		String argument = type.signature == null || type.signature.length() > MAX_SIGNATURE ? null : argument(type.signature);
		if (argument == null) {
			throw new RefusedClassException("Could not find signature for CapabilityToken on " + type.name + " from " + type.signature);
		}
		MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, METHOD, DESCRIPTOR, null, null);
		method.instructions.add(new LdcInsnNode(argument));
		method.instructions.add(new InsnNode(Opcodes.ARETURN));
		method.maxStack = 1;
		method.maxLocals = 1;
		type.methods.add(method);
		return true;
	}

	/** The token's own method is final so that only this overrides it. */
	private static boolean open(ClassNode token) {
		boolean changed = false;
		for (MethodNode method : token.methods) {
			if (!method.name.equals(METHOD) || !method.desc.equals(DESCRIPTOR) || (method.access & Opcodes.ACC_FINAL) == 0) continue;
			method.access &= ~Opcodes.ACC_FINAL;
			changed = true;
		}
		return changed;
	}

	/** The class that the signature gives the token as its type argument, or null if it gives none. */
	private static String argument(String signature) {
		Deque<String> open = new ArrayDeque<>();
		String[] found = {null};
		new SignatureReader(signature).accept(new SignatureVisitor(Opcodes.ASM9) {
			@Override
			public void visitClassType(String name) {
				open.push(name);
			}

			@Override
			public void visitInnerClassType(String name) {
				open.push(open.pop() + '$' + name);
			}

			@Override
			public void visitEnd() {
				String ended = open.pop();
				if (TOKEN.equals(open.peek())) found[0] = ended;
			}
		});
		return found[0];
	}
}
