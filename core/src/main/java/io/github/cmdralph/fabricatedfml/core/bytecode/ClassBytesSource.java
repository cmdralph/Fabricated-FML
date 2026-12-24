package io.github.cmdralph.fabricatedfml.core.bytecode;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.tree.ClassNode;

/** Supplies raw class file bytes by internal name. Implementations never define or load classes. */
@FunctionalInterface
public interface ClassBytesSource {
	/**
	 * Parsed, a class takes some forty times its size, and each core parses one at a time. The largest seen in a mod, a
	 * library of Kotlin's, takes three quarters of a megabyte, the game's a quarter.
	 */
	int MAX_PARSED = 1 << 20;

	/**
	 * @param internalName e.g. {@code net/minecraft/world/level/Level}
	 * @return the class file bytes, or {@code null} if this source does not contain the class
	 */
	byte[] read(String internalName) throws IOException;

	/**
	 * Whether the source has the class: for one that makes its classes when they are read, without making one.
	 */
	default boolean contains(String internalName) throws IOException {
		return read(internalName) != null;
	}

	/**
	 * The class parsed as a tree, or {@code null} when this source doesn't have it or it can't be read (a corrupt or
	 * hostile class file is treated as absent; callers report the consequence). A hostile class may nest annotations
	 * without end (a stack overflow) or, for ASM before 9.9, claim an attribute larger than an array holds. A class of
	 * more than {@link #MAX_PARSED} bytes isn't parsed.
	 *
	 * @param parsingOptions {@link ClassReader} options, e.g. {@link ClassReader#SKIP_CODE}
	 */
	default ClassNode readNode(String internalName, int parsingOptions) {
		ClassNode node = new ClassNode();
		return visit(internalName, node, parsingOptions) ? node : null;
	}

	/**
	 * Shows the class to a visitor, under the limits of {@link #readNode}: for one that keeps less of it than a tree does.
	 * False where this source doesn't have it or it can't be read; what the visitor got by then doesn't count.
	 */
	default boolean visit(String internalName, ClassVisitor visitor, int parsingOptions) {
		try {
			byte[] data = read(internalName);
			if (data == null || data.length > MAX_PARSED || !ClassLimits.allow(data)) return false;
			new ClassReader(data).accept(visitor, parsingOptions);
			return true;
		} catch (IOException | RuntimeException | StackOverflowError e) {
			return false;
		}
	}

	/** A source with no classes. */
	ClassBytesSource EMPTY = name -> null;

	/** Tries {@code this} first, then {@code other}. */
	default ClassBytesSource or(ClassBytesSource other) {
		ClassBytesSource first = this;
		return new ClassBytesSource() {
			@Override
			public byte[] read(String name) throws IOException {
				byte[] data = first.read(name);
				return data != null ? data : other.read(name);
			}

			@Override
			public boolean contains(String name) throws IOException {
				return first.contains(name) || other.contains(name);
			}
		};
	}

	/** How many bytes the names of classes a memo doesn't have may take in it, each about 100 and its length. */
	int MAX_ABSENT = 16 << 20;

	/**
	 * This source, each class read from it once, and whether it has one, kept: for classes that don't change, which a
	 * discovery reads again and again (pre-flight, translation and the linkage checks each read the game's). Callers
	 * never change the bytes they are given. Thread-safe: two threads reading a class first at once both get one copy.
	 * A read that throws is not kept, nor is what isn't there once that is more than any real set of mods asks for.
	 */
	default ClassBytesSource memoised() {
		ClassBytesSource source = this;
		byte[] absent = new byte[0];
		Map<String, byte[]> read = new ConcurrentHashMap<>();
		// Those the source said it has, without being asked for them.
		Set<String> there = ConcurrentHashMap.newKeySet();
		AtomicLong absentBytes = new AtomicLong();
		return new ClassBytesSource() {
			@Override
			public byte[] read(String name) throws IOException {
				byte[] kept = read.get(name);
				if (kept == null) {
					byte[] data = source.read(name);
					kept = data == null ? keepAbsent(name) : read.putIfAbsent(name, data);
					if (kept == null) kept = data;
				}
				return kept == absent ? null : kept;
			}

			@Override
			public boolean contains(String name) throws IOException {
				byte[] kept = read.get(name);
				if (kept != null) return kept != absent;
				if (there.contains(name)) return true;
				boolean has = source.contains(name);
				if (has) there.add(name);
				else keepAbsent(name);
				return has;
			}

			/** What is kept for the name now: its bytes where another thread read them first, null where no more names are kept. */
			private byte[] keepAbsent(String name) {
				if (absentBytes.get() > MAX_ABSENT) return null;
				absentBytes.addAndGet(100 + name.length());
				byte[] first = read.putIfAbsent(name, absent);
				return first == null ? absent : first;
			}
		};
	}
}
