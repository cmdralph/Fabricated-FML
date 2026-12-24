package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * What is above the classes that Forge jars name, which is what their members are looked up through. It speaks Mojang's names,
 * as the jars do. The game and the platform have their classes under the names of the game that runs, so those are asked by
 * these; other jars are asked as they were found. A class of the game or the platform comes before a jar's of the same name,
 * as at runtime. Safe to use from several threads.
 */
final class ModHierarchy {
	private static final String JAVA = "java/";
	private static final String SUFFIX = ".class";

	private final Names names;
	private final ClassBytesSource running;
	private final List<Path> jars;
	private final JarPool pool;
	private final Map<String, List<String>> runningKnown = new ConcurrentHashMap<>();
	private final Map<String, Answer> jarsKnown = new ConcurrentHashMap<>();
	private OpenJars others;

	/** @param from the jar that had the class; null when none did */
	private record Answer(List<String> above, Path from) {
	}

	/**
	 * @param running the game's classes and the platform's, by the names that the running game has
	 * @param jars    all jars of mods and libraries as they were found, in the order in which one is asked before another
	 */
	ModHierarchy(Names names, ClassBytesSource running, List<Path> jars, JarPool pool) {
		this.names = names;
		this.running = running;
		this.jars = List.copyOf(jars);
		this.pool = pool;
	}

	/**
	 * For one jar, whose own classes come first.
	 *
	 * @param outside  is given each class that the jar's copy depends on but the jar, the game and the platform don't have, or
	 *                 rather another jar does, with the answer
	 * @param answered is given each jar that an answer was taken from
	 */
	Names.Supertypes of(SafeArchive jar, Map<String, List<String>> outside, Set<Path> answered) {
		ClassBytesSource own = name -> jar.read(name + SUFFIX);
		return type -> {
			if (type.startsWith(JAVA)) return List.of();
			List<String> above = above(own, type);
			if (above != null) return above;
			above = fromRunning(type);
			if (above != null) return above;
			Answer answer = fromJars(type);
			outside.put(type, answer.above());
			if (answer.from() != null) answered.add(answer.from());
			return answer.above();
		};
	}

	/** The same by the names of the running game, which a class has once it is renamed. */
	Names.Supertypes renamed(Names.Supertypes byMojang) {
		return type -> byMojang.of(names.original(type)).stream().map(names::type).toList();
	}

	/** What {@link #of} answers for a class that isn't the jar's own: to tell whether an earlier answer still holds. */
	List<String> outside(String type) {
		List<String> above = fromRunning(type);
		return above != null ? above : fromJars(type).above();
	}

	/** Null where neither the game nor the platform has the class. */
	private List<String> fromRunning(String type) {
		List<String> known = runningKnown.get(type);
		if (known != null) return known;
		List<String> above = above(running, names.type(type));
		if (above == null) return null;
		known = above.stream().map(names::original).toList();
		runningKnown.put(type, known);
		return known;
	}

	private Answer fromJars(String type) {
		Answer known = jarsKnown.get(type);
		if (known != null) return known;
		OpenJars open = others();
		List<String> above = above(open, type);
		SafeArchive from = above == null ? null : open.from(type);
		Path jar = from == null ? null : jars.stream().filter(path -> open.get(path) == from).findFirst().orElse(null);
		known = new Answer(above == null ? List.of() : above, jar);
		jarsKnown.put(type, known);
		return known;
	}

	/** Opened only when a class is looked for that isn't the game's, the platform's or the asking jar's. */
	private synchronized OpenJars others() {
		if (others == null) others = new OpenJars(jars, pool);
		return others;
	}

	/** The superclass and then the interfaces of a class, or null where the source doesn't have it or it can't be read. */
	private static List<String> above(ClassBytesSource source, String name) {
		Header header = new Header();
		return source.visit(name, header, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES) ? header.above : null;
	}

	private static final class Header extends ClassVisitor {
		private final List<String> above = new ArrayList<>();

		private Header() {
			super(Opcodes.ASM9);
		}

		@Override
		public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
			if (superName != null) above.add(superName);
			if (interfaces != null) above.addAll(List.of(interfaces));
		}
	}
}
