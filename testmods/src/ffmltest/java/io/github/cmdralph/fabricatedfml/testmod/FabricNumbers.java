package io.github.cmdralph.fabricatedfml.testmod;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;

import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntMaps;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

/** A registry's numbers as Fabric API changes them. It is named by reflection only, as the test mods are built without it. */
final class FabricNumbers {
	private static final String SYNC = "net.fabricmc.fabric.impl.registry.sync.RemappableRegistry";
	private static final String CALLBACK = "net.fabricmc.fabric.api.event.registry.RegistryIdRemapCallback";

	private static Int2IntMap changes = Int2IntMaps.EMPTY_MAP;

	private FabricNumbers() {
	}

	/** Gives the entries the numbers of a server that has only these, and listens for the next change as a mod does. */
	static void take(Registry<?> registry, List<Identifier> entries) throws ReflectiveOperationException {
		Object2IntMap<Identifier> numbers = new Object2IntOpenHashMap<>();
		entries.forEach(entry -> numbers.put(entry, numbers.size()));
		Class<?> mode = Class.forName(SYNC + "$RemapMode");
		Class.forName(SYNC).getMethod("remap", Object2IntMap.class, mode).invoke(registry, numbers, mode.getField("REMOTE").get(null));

		Class<?> callback = Class.forName(CALLBACK);
		var getter = Class.forName(CALLBACK + "$RemapState").getMethod("getRawIdChangeMap");
		InvocationHandler listens = (proxy, method, arguments) -> {
			if (method.getDeclaringClass() == Object.class) {
				return switch (method.getName()) {
					case "equals" -> proxy == arguments[0];
					case "hashCode" -> System.identityHashCode(proxy);
					default -> "a listener of ffmltest";
				};
			}

			changes = (Int2IntMap) getter.invoke(arguments[0]);
			return null;
		};
		Object listener = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[] {callback}, listens);
		Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class)
				.invoke(callback.getMethod("event", Registry.class).invoke(null, registry), listener);
	}

	/** @return what the listener was told that a number became; -1 when it was told nothing of it */
	static int told(int number) {
		return changes.getOrDefault(number, -1);
	}
}
