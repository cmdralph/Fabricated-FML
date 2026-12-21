package io.github.cmdralph.fabricatedfml.tools.api;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** Brings the 1.20.1 game, Forge and its API to Intermediary names. */
final class ForgeNames {
	private ForgeNames() {
	}

	/** The inputs in Intermediary names. The game keeps only its declarations, which is all a link check reads of it. */
	static Inputs toIntermediary(Inputs inputs, ForgeMappings mappings) throws InputException {
		if (inputs.game().keySet().stream().noneMatch(mappings::names)) {
			throw new InputException("The Mojang mappings name none of the game jars' classes: they are for another version or not obfuscated");
		}
		Map<String, byte[]> game = remap(inputs.game(), mappings.toForge(), ClassReader.SKIP_CODE);
		ClassIndex world = new ClassIndex(source(game).or(source(inputs.api())).or(source(inputs.platform())).or(source(inputs.libraries())));
		Remapper remapper = new ToIntermediary(mappings, world, game.keySet());
		return new Inputs(remap(game, remapper, ClassReader.SKIP_CODE), remap(inputs.api(), remapper, ClassReader.SKIP_FRAMES),
				remap(inputs.platform(), remapper, ClassReader.SKIP_FRAMES), inputs.libraries(), inputs.leftOut());
	}

	private static ClassBytesSource source(Map<String, byte[]> classes) {
		return classes::get;
	}

	private static Map<String, byte[]> remap(Map<String, byte[]> classes, Remapper remapper, int options) throws InputException {
		Map<String, byte[]> remapped = new TreeMap<>();
		for (Map.Entry<String, byte[]> each : classes.entrySet()) {
			try {
				ClassWriter writer = new ClassWriter(0);
				new ClassReader(each.getValue()).accept(new ClassRemapper(writer, remapper), options);
				remapped.put(remapper.map(each.getKey()), writer.toByteArray());
			} catch (RuntimeException e) {
				throw new InputException("Cannot rename the class " + each.getKey() + " (" + e + ")", e);
			}
		}
		return remapped;
	}

	/**
	 * From Forge's names to Intermediary. A member is renamed where its class, or else the nearest supertype listed with
	 * it, is the game's: so are the overrides in Forge's own classes and the references that go through them.
	 */
	private static final class ToIntermediary extends Remapper {
		private final ForgeMappings mappings;
		private final ClassIndex world;
		private final Set<String> game;

		/** @param world the classes in Forge's names */
		ToIntermediary(ForgeMappings mappings, ClassIndex world, Set<String> game) {
			super(Opcodes.ASM9);
			this.mappings = mappings;
			this.world = world;
			this.game = game;
		}

		@Override
		public String map(String name) {
			return mappings.intermediaryClass(name);
		}

		@Override
		public String mapMethodName(String owner, String name, String descriptor) {
			if (name.startsWith("<") || owner.startsWith("[")) return name;
			return find(owner, name, name + descriptor, true);
		}

		@Override
		public String mapFieldName(String owner, String name, String descriptor) {
			return find(owner, name, name + ":" + descriptor, false);
		}

		/**
		 * A lambda's name is that of the interface method it implements, which may be the game's. ASM 9.9 does not rename
		 * it by itself.
		 */
		@Override
		public String mapInvokeDynamicMethodName(String name, String descriptor, Handle bootstrap, Object... arguments) {
			if (!bootstrap.getOwner().equals("java/lang/invoke/LambdaMetafactory") || arguments.length == 0
					|| !(arguments[0] instanceof Type erased) || erased.getSort() != Type.METHOD) return name;
			Type made = Type.getReturnType(descriptor);
			return made.getSort() == Type.OBJECT ? mapMethodName(made.getInternalName(), name, erased.getDescriptor()) : name;
		}

		/** Records' components are fields of the same name. */
		@Override
		public String mapRecordComponentName(String owner, String name, String descriptor) {
			return mapFieldName(owner, name, descriptor);
		}

		private String find(String owner, String name, String declaration, boolean method) {
			Deque<String> queue = new ArrayDeque<>();
			Set<String> seen = new HashSet<>();
			queue.add(owner);
			while (!queue.isEmpty()) {
				String type = queue.poll();
				if (!seen.add(type)) continue;
				String found = mappings.listed(type, method ? declaration : name);
				ClassIndex.ClassInfo info = world.get(type);
				if (info == null) {
					if (found != null) return found;
					continue;
				}
				if (method) {
					if (found != null) return found;
					// Forge's own method that can override nothing keeps its name; any other is looked for further up.
					Integer access = info.methodAccess(declaration);
					if (access != null && !game.contains(type) && (access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) != 0) return name;
				} else if (info.fieldAccess(declaration) != null) {
					// Fields override nothing: the one declared here is the one meant.
					return found != null ? found : name;
				}
				if (info.superName() != null) queue.add(info.superName());
				queue.addAll(info.interfaces());
			}
			return name;
		}
	}
}
