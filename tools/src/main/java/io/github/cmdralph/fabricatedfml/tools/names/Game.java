package io.github.cmdralph.fabricatedfml.tools.names;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.Remapper;

/**
 * The game as Forge mods name it, classes by Mojang's names and members by SRG names, with what each is called in the game that
 * Fabric Loader runs. The three files of names meet in the obfuscated jar, which also has the hierarchy.
 *
 * @param types the classes by Mojang's name
 */
record Game(Map<String, Type> types) {
	/**
	 * A field or method.
	 *
	 * @param name       the SRG name
	 * @param descriptor in Mojang's class names
	 */
	record Declaration(String name, String descriptor, int access, String runtimeName, String runtimeDescriptor) {
		boolean isMethod() {
			return descriptor.startsWith("(");
		}

		/** A constructor or class initializer, whose name is the same everywhere. */
		boolean isInitializer() {
			return name.startsWith("<");
		}

		boolean is(int flags) {
			return (access & flags) != 0;
		}

		/** A method that the compiler made to lead to another. The obfuscated game marks some of them as synthetic only. */
		boolean isBridge() {
			return isMethod() && is(Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC);
		}

		/** What a table of names looks it up by, besides its owner. */
		String key() {
			return isMethod() ? name + descriptor : name;
		}
	}

	/** @param runtime the class's name in the game that runs */
	record Type(String name, String runtime, int access, String superName, List<String> interfaces, List<Declaration> fields,
			List<Declaration> methods) {
		boolean isInterface() {
			return (access & Opcodes.ACC_INTERFACE) != 0;
		}

		/** The superclass, if any, and then the interfaces. */
		List<String> supertypes() {
			List<String> types = new ArrayList<>(interfaces.size() + 1);
			if (superName != null) types.add(superName);
			types.addAll(interfaces);
			return types;
		}
	}

	/** The superclass and then the interfaces of a class; nothing for one that isn't the game's. */
	List<String> supertypes(String name) {
		Type type = types.get(name);
		return type == null ? List.of() : type.supertypes();
	}

	/** The class and the game's classes above it, superclasses before interfaces: the order in which core looks for a member. */
	List<Type> lineage(String name) {
		return walk(name, this::supertypes).stream().map(types::get).filter(type -> type != null).toList();
	}

	/** The type and all that {@code above} leads to from it, each once, depth first. */
	static List<String> walk(String type, Function<String, List<String>> above) {
		Set<String> seen = new HashSet<>();
		List<String> found = new ArrayList<>();
		Deque<String> left = new ArrayDeque<>(List.of(type));
		while (!left.isEmpty()) {
			String next = left.pop();
			if (!seen.add(next)) continue;
			found.add(next);
			List<String> types = above.apply(next);
			for (int i = types.size() - 1; i >= 0; i--) left.push(types.get(i));
		}
		return found;
	}

	/** @param jar the classes of the obfuscated game */
	static Game join(Map<String, JarClass> jar, Mappings mappings) throws TableException {
		Join join = new Join(jar, mappings);
		Map<String, Type> types = new TreeMap<>();
		for (JarClass each : jar.values()) {
			Type type = join.type(each);
			if (types.put(type.name(), type) != null) throw new TableException("Two classes are called " + type.name());
		}
		return new Game(types);
	}

	/** Brings one class of the obfuscated jar to both kinds of names. */
	private static final class Join {
		private static final int OVERRIDES_NOTHING = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;

		private final Map<String, JarClass> jar;
		private final Mappings mappings;
		private final Remapper mojang;
		private final Remapper runtime;

		Join(Map<String, JarClass> jar, Mappings mappings) {
			this.jar = jar;
			this.mappings = mappings;
			this.mojang = renaming(mappings.mojang());
			this.runtime = renaming(mappings.classes());
		}

		private static Remapper renaming(Map<String, String> classes) {
			return new Remapper(Opcodes.ASM9) {
				@Override
				public String map(String name) {
					return classes.getOrDefault(name, name);
				}
			};
		}

		Type type(JarClass each) throws TableException {
			String name = each.name();
			if (!mappings.mojang().containsKey(name) || !mappings.srg().containsKey(name)) {
				throw new TableException("The inputs are not of one version: the class " + name + " of the jar has no Mojang or SRG names");
			}
			List<Declaration> fields = new ArrayList<>();
			for (JarClass.Member field : each.fields()) {
				String listed = listed(name, field.name() + ":" + field.descriptor());
				fields.add(new Declaration(srg(name, field.name()), mojang.mapDesc(field.descriptor()), field.access(),
						listed != null ? listed : field.name(), runtime.mapDesc(field.descriptor())));
			}
			List<Declaration> methods = new ArrayList<>();
			for (JarClass.Member method : each.methods()) {
				boolean isInitializer = method.name().startsWith("<");
				methods.add(new Declaration(isInitializer ? method.name() : srg(name, method.name() + method.descriptor()),
						mojang.mapMethodDesc(method.descriptor()), method.access(),
						isInitializer ? method.name() : runtimeName(each, method), runtime.mapMethodDesc(method.descriptor())));
			}
			return new Type(mojang.map(name), runtime.map(name), each.access(), each.superName() == null ? null : mojang.map(each.superName()),
					each.interfaces().stream().map(mojang::map).toList(), fields, methods);
		}

		private String srg(String owner, String key) throws TableException {
			String name = mappings.srg().get(owner).get(key);
			if (name == null) throw new TableException("The inputs are not of one version: no SRG name for " + owner + "." + key);
			return name;
		}

		private String listed(String owner, String key) {
			return mappings.intermediary().getOrDefault(owner, Map.of()).get(key);
		}

		/** Intermediary lists a method where it is first declared. A method that it doesn't list keeps its name. */
		private String runtimeName(JarClass owner, JarClass.Member method) {
			String key = method.name() + method.descriptor();
			String own = listed(owner.name(), key);
			if (own != null) return own;
			if ((method.access() & OVERRIDES_NOTHING) != 0) return method.name();
			for (String above : walk(owner.name(), this::above)) {
				String found = listed(above, key);
				if (found != null && !overridesNothing(above, method)) return found;
			}
			return method.name();
		}

		private List<String> above(String name) {
			JarClass type = jar.get(name);
			if (type == null) return List.of();
			List<String> types = new ArrayList<>();
			if (type.superName() != null) types.add(type.superName());
			types.addAll(type.interfaces());
			return types;
		}

		private boolean overridesNothing(String owner, JarClass.Member method) {
			JarClass type = jar.get(owner);
			return type != null && type.methods().stream().anyMatch(declared -> declared.name().equals(method.name())
					&& declared.descriptor().equals(method.descriptor()) && (declared.access() & OVERRIDES_NOTHING) != 0);
		}
	}
}
