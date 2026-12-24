package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/** Fabric API by reflection, as the test mods are built without it. Its types have other names at run time than here. */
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

	/** Has an event tell a listener, which gets the arguments of its one method. */
	static void listen(String events, String event, String callback, Consumer<Object[]> listener) {
		InvocationHandler handler = (proxy, method, arguments) -> {
			if (method.getDeclaringClass() == Object.class) {
				return switch (method.getName()) {
					case "equals" -> proxy == arguments[0];
					case "hashCode" -> System.identityHashCode(proxy);
					default -> "a listener of " + OnFabric.ID;
				};
			}
			listener.accept(arguments);
			return null;
		};
		try {
			Class<?> type = Class.forName(callback);
			call("net.fabricmc.fabric.api.event.Event", constant(events, event), "register",
					Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
		} catch (ClassNotFoundException e) {
			throw new IllegalStateException(e);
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
