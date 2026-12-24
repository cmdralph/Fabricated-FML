package io.github.cmdralph.fabricatedfml.tools.games;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Verification;

/** What has to hold of the games for the generators to compare them. A game that fails a check is not stamped. */
final class GameCheck {
	private static final Pattern SRG = Pattern.compile("[mf]_\\d+_");
	private static final Pattern SRG_IN_TEXT = Pattern.compile("(?<![A-Za-z0-9])[mf]_\\d+_");

	/**
	 * How the patched game differs from the plain one, by class.
	 *
	 * @param changed    named by a patch or a coremod, and different
	 * @param added      new classes
	 * @param restated   named by nothing, with the same members and code: only attributes differ
	 * @param untouched  named by a patch or a coremod, and no different
	 */
	record Differences(List<String> changed, List<String> added, List<String> restated, List<String> untouched) {
	}

	private GameCheck() {
	}

	/**
	 * Compares the classes of the two games, line numbers, local variables and frames aside.
	 *
	 * @param named the classes that a patch file or a coremod names, and what is nested in them, by their names here
	 * @throws GameException when a class that nothing names differs in more than attributes, when a class is new that
	 *                       nothing names, or when one is gone
	 */
	static Differences compare(Map<String, byte[]> plain, Map<String, byte[]> patched, Set<String> named) throws GameException {
		Differences found = new Differences(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
		List<String> wrong = new ArrayList<>();
		for (Map.Entry<String, byte[]> file : new TreeMap<>(patched).entrySet()) {
			if (!file.getKey().endsWith(".class")) continue;
			String name = file.getKey().substring(0, file.getKey().length() - ".class".length());
			boolean isNamed = named.contains(name);
			byte[] before = plain.get(file.getKey());
			if (before == null) {
				(isNamed ? found.added() : wrong).add(name);
			} else if (Arrays.equals(whole(before), whole(file.getValue()))) {
				if (isNamed) found.untouched().add(name);
			} else if (isNamed) {
				found.changed().add(name);
			} else if (Arrays.equals(substance(before), substance(file.getValue()))) {
				found.restated().add(name);
			} else {
				wrong.add(name);
			}
		}
		for (String entry : plain.keySet()) {
			if (entry.endsWith(".class") && !patched.containsKey(entry)) wrong.add(entry + " is gone");
		}
		if (!wrong.isEmpty()) {
			throw new GameException(wrong.size() + " classes of the patched game differ that no patch or coremod names: " + first(wrong));
		}
		return found;
	}

	private static ClassNode tree(byte[] data) {
		ClassNode type = new ClassNode();
		new ClassReader(data).accept(type, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		return type;
	}

	private static byte[] written(ClassNode type) {
		ClassWriter writer = new ClassWriter(0);
		type.accept(writer);
		return writer.toByteArray();
	}

	private static byte[] whole(byte[] data) {
		return written(tree(data));
	}

	/** What the JVM and a fingerprint of code go by: the hierarchy, the members and the instructions. */
	private static byte[] substance(byte[] data) {
		ClassNode type = tree(data);
		type.signature = null;
		type.innerClasses.clear();
		type.outerClass = null;
		type.outerMethod = null;
		type.outerMethodDesc = null;
		type.visibleAnnotations = null;
		type.invisibleAnnotations = null;
		type.recordComponents = null;
		type.attrs = null;
		// Forge's tools make the jar with SRG names from the official one and mark the fields of records private on the way,
		// which the official jar's obfuscation had dropped.
		boolean isRecord = "java/lang/Record".equals(type.superName);
		for (FieldNode field : type.fields) {
			if (isRecord && (field.access & Opcodes.ACC_STATIC) == 0) field.access &= ~Opcodes.ACC_PRIVATE;
			field.signature = null;
			field.visibleAnnotations = null;
			field.invisibleAnnotations = null;
		}
		for (MethodNode method : type.methods) {
			method.signature = null;
			method.parameters = null;
			method.visibleAnnotations = null;
			method.invisibleAnnotations = null;
			method.visibleParameterAnnotations = null;
			method.invisibleParameterAnnotations = null;
		}
		return written(type);
	}

	/**
	 * Every SRG name of a member that is left: none may be. Forge's patches add a few fields that are named like one and
	 * stand for nothing of the game's: those are the ones that the table of names doesn't have.
	 *
	 * @return the number of strings that have an SRG name in them and aren't a name by themselves
	 */
	static int noSrgNames(Map<String, byte[]> classes, Names names) throws GameException {
		Set<String> own = new TreeSet<>();
		classes.forEach((entry, data) -> {
			if (!entry.endsWith(".class")) return;
			for (String field : fields(data)) {
				if (SRG.matcher(field).matches() && !names.isMember(field)) own.add(field);
			}
		});
		Set<String> left = new TreeSet<>();
		int[] texts = {0};
		Remapper scan = new Remapper(Opcodes.ASM9) {
			@Override
			public String mapMethodName(String owner, String name, String descriptor) {
				return seen(owner, name);
			}

			@Override
			public String mapFieldName(String owner, String name, String descriptor) {
				if (!own.contains(name)) seen(owner, name);
				return name;
			}

			@Override
			public String mapRecordComponentName(String owner, String name, String descriptor) {
				if (!own.contains(name)) seen(owner, name);
				return name;
			}

			@Override
			public String mapInvokeDynamicMethodName(String name, String descriptor, Handle bootstrap, Object... arguments) {
				return seen("a call site", name);
			}

			@Override
			public Object mapValue(Object value) {
				if (value instanceof String text) {
					if (!SRG.matcher(text).matches()) texts[0] += SRG_IN_TEXT.matcher(text).find() ? 1 : 0;
					else if (!own.contains(text)) left.add("\"" + text + "\"");
				}
				return super.mapValue(value);
			}

			private String seen(String owner, String name) {
				if (SRG.matcher(name).matches()) left.add(owner + '.' + name);
				return name;
			}
		};
		classes.forEach((entry, data) -> {
			if (!entry.endsWith(".class")) return;
			new ClassReader(data).accept(new ClassRemapper(Opcodes.ASM9, new ClassWriter(0), scan) {
			}, 0);
		});
		if (!left.isEmpty()) throw new GameException(left.size() + " SRG names are left: " + first(new ArrayList<>(left)));
		return texts[0];
	}

	private static Set<String> fields(byte[] data) {
		Set<String> fields = new TreeSet<>();
		new ClassReader(data).accept(new ClassVisitor(Opcodes.ASM9) {
			@Override
			public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
				fields.add(name);
				return null;
			}
		}, ClassReader.SKIP_CODE);
		return fields;
	}

	/**
	 * Asks the JDK's verifier about every class.
	 *
	 * @param classes   a whole game, with what is added to it
	 * @param libraries what it is run with, which the verifier has to know to tell a class from an interface
	 */
	static void verify(Map<String, byte[]> classes, ClassBytesSource libraries) throws GameException {
		Verification verification = new Verification(new ClassIndex(Jars.classes(classes).or(libraries).or(ClassIndex.JDK)));
		List<Map.Entry<String, byte[]>> all = classes.entrySet().stream().filter(file -> file.getKey().endsWith(".class")).toList();
		List<String> failures = all.parallelStream().map(file -> {
			String failure = verification.check(file.getValue());
			return failure == null ? null : file.getKey() + ": " + failure;
		}).filter(failure -> failure != null).sorted().toList();
		if (!failures.isEmpty()) throw new GameException(failures.size() + " classes don't verify: " + first(failures));
	}

	private static String first(List<String> all) {
		return String.join(", ", all.subList(0, Math.min(all.size(), 10)));
	}
}
