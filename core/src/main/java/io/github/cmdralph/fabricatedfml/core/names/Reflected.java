package io.github.cmdralph.fabricatedfml.core.names;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Type;

/**
 * Members that are asked for by the names that Forge mods have while the game runs, which has others. Most names say alone
 * which member they mean; the rest are told apart by the class that is asked.
 */
public final class Reflected {
	private final Names names;

	public Reflected(Names names) {
		this.names = names;
	}

	/** As {@link Class#getDeclaredMethod}, under either name. */
	public Method method(Class<?> owner, String name, Class<?>... parameters) throws NoSuchMethodException {
		try {
			return owner.getDeclaredMethod(name, parameters);
		} catch (NoSuchMethodException e) {
			StringBuilder written = new StringBuilder("(");
			for (Class<?> parameter : parameters) written.append(original(parameter));
			Hierarchy hierarchy = new Hierarchy();
			String found = names.methodStarting(hierarchy.know(owner), name, written.append(')').toString(), hierarchy);
			if (found.equals(name)) throw e;
			return owner.getDeclaredMethod(found, parameters);
		}
	}

	/** As {@link Class#getDeclaredField}, under either name. */
	public Field field(Class<?> owner, String name) throws NoSuchFieldException {
		try {
			return owner.getDeclaredField(name);
		} catch (NoSuchFieldException e) {
			Hierarchy hierarchy = new Hierarchy();
			String found = names.field(hierarchy.know(owner), name, hierarchy);
			if (found.equals(name)) throw e;
			return owner.getDeclaredField(found);
		}
	}

	/** A type's descriptor with the name that Forge mods have for its class. */
	private String original(Class<?> type) {
		if (type.isArray()) return "[" + original(type.getComponentType());
		return type.isPrimitive() ? Type.getDescriptor(type) : "L" + names.original(Type.getInternalName(type)) + ";";
	}

	/** The classes above one, under the names that the table gives its owners by. */
	private final class Hierarchy implements Names.Supertypes {
		private final Map<String, Class<?>> known = new HashMap<>();

		private String know(Class<?> type) {
			String name = names.original(Type.getInternalName(type));
			known.put(name, type);
			return name;
		}

		@Override
		public List<String> of(String name) {
			Class<?> type = known.get(name);
			if (type == null) return List.of();
			List<String> above = new ArrayList<>();
			if (type.getSuperclass() != null) above.add(know(type.getSuperclass()));
			for (Class<?> each : type.getInterfaces()) above.add(know(each));
			return above;
		}
	}
}
