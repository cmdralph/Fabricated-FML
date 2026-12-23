package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.Redirects;

/**
 * Where a mod asks whether an object is of a type of the platform's for which Fabric has another class, as the class
 * loader's. The classes that ask are copied with the question answered. A mod that also casts to the type keeps its
 * question: what it is told of would fail there. So does a class of which the jar has another copy for newer Javas, which
 * would never be loaded, and one in the folder of our own file.
 */
final class TypeChecks {
	/** The first Java for which a jar may have classes of its own. */
	private static final int FIRST_VERSIONED = 9;

	private final Map<String, String> answers;
	private final List<String> asking = new ArrayList<>();
	private final Set<String> cast = new HashSet<>();

	/** @param answers {@link Platform#typeChecks} */
	TypeChecks(Map<String, String> answers) {
		this.answers = answers;
	}

	/** Every class of the mod has to pass here before {@link #answered}. */
	void look(ClassNode node) {
		boolean asks = false;
		for (MethodNode method : node.methods) {
			for (AbstractInsnNode code : method.instructions) {
				if (!(code instanceof TypeInsnNode type) || !answers.containsKey(type.desc)) continue;
				if (type.getOpcode() == Opcodes.INSTANCEOF) asks = true;
				else if (type.getOpcode() == Opcodes.CHECKCAST) cast.add(type.desc);
			}
		}
		if (asks) asking.add(node.name + ".class");
	}

	private static boolean isCopied(SafeArchive jar, String entry) {
		return !entry.startsWith(Translator.FOLDER) && IntStream.rangeClosed(FIRST_VERSIONED, Runtime.version().feature())
				.noneMatch(java -> jar.contains("META-INF/versions/" + java + "/" + entry));
	}

	/** The classes that go before the mod's own, by their entries. */
	Map<String, byte[]> answered(SafeArchive jar) throws IOException {
		return LanguageOverlay.rewritten(jar, asking.stream().filter(entry -> isCopied(jar, entry)).toList(), new Redirects.Targets() {
			@Override
			public String of(String owner, String name, String descriptor) {
				return null;
			}

			@Override
			public String ofCheck(String type) {
				return cast.contains(type) ? null : answers.get(type);
			}
		});
	}
}
