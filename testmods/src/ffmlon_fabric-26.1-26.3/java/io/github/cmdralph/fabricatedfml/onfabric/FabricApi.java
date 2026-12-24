package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Method;

import org.jspecify.annotations.Nullable;

/** Fabric API by reflection, as the test mods are built without it. */
final class FabricApi {
	private FabricApi() {
	}

	/** Calls the public method of that name that takes the arguments. */
	static @Nullable Object call(String type, @Nullable Object on, String name, Object... arguments) {
		try {
			for (Method method : Class.forName(type).getMethods()) {
				if (method.getName().equals(name) && takes(method, arguments)) return method.invoke(on, arguments);
			}
			throw new IllegalStateException(type + " has no " + name + " for this");
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(type + "." + name + " can't be called", e);
		}
	}

	static Object constant(String type, String name) {
		try {
			return Class.forName(type).getField(name).get(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(type + "." + name + " can't be read", e);
		}
	}

	private static boolean takes(Method method, Object[] arguments) {
		Class<?>[] types = method.getParameterTypes();
		if (types.length != arguments.length) return false;
		for (int i = 0; i < types.length; i++) {
			if (!types[i].isPrimitive() && !types[i].isInstance(arguments[i])) return false;
		}
		return true;
	}
}
