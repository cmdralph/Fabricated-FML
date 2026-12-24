package io.github.cmdralph.fabricatedfml.probe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.ICapabilityProvider;

/** Which of the capabilities there are, Forge's and mods', a block entity, an entity or a stack answers. */
final class Answers {
	private static final String FORGE = "net.minecraftforge.";

	private Answers() {
	}

	/** Every capability anyone has asked for or registered; Forge keeps them to itself, under names of its own. */
	private static List<Capability<?>> capabilities() throws ReflectiveOperationException {
		var providers = CapabilityManager.class.getDeclaredField("providers");
		providers.setAccessible(true);
		Map<?, ?> byName = (Map<?, ?>) providers.get(CapabilityManager.INSTANCE);
		Collection<?> all;
		synchronized (byName) {
			all = List.copyOf(byName.values());
		}
		List<Capability<?>> capabilities = new ArrayList<>();
		all.forEach(capability -> capabilities.add((Capability<?>) capability));
		capabilities.sort(Comparator.comparing(Capability::getName));
		return capabilities;
	}

	private static String name(Capability<?> capability) {
		return capability.getName().replace('/', '.');
	}

	/** The registered capabilities that are not Forge's. */
	static List<String> registered() throws ReflectiveOperationException {
		return capabilities().stream().filter(Capability::isRegistered).map(Answers::name)
				.filter(name -> !name.startsWith(FORGE)).toList();
	}

	/** For what has sides: each capability with the sides that answer, "none" for a question that names no side. */
	static List<String> sided(ICapabilityProvider provider) throws ReflectiveOperationException {
		List<String> answers = new ArrayList<>();
		for (Capability<?> capability : capabilities()) {
			List<String> sides = new ArrayList<>();
			if (provider.getCapability(capability, null).isPresent()) {
				sides.add("none");
			}
			for (Direction side : Direction.values()) {
				if (provider.getCapability(capability, side).isPresent()) {
					sides.add(side.getName());
				}
			}
			if (!sides.isEmpty()) {
				answers.add(name(capability) + ":" + String.join(",", sides));
			}
		}
		return answers;
	}

	static List<String> unsided(ICapabilityProvider provider) throws ReflectiveOperationException {
		return capabilities().stream().filter(capability -> provider.getCapability(capability, null).isPresent())
				.map(Answers::name).toList();
	}
}
