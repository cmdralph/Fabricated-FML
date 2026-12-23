package io.github.cmdralph.fabricatedfml.testlanguage;

import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.IModBusEvent;
import net.neoforged.neoforgespi.language.IModInfo;

/** A mod of {@link TestLanguage}. */
final class TestContainer extends ModContainer {
	private final IEventBus bus = BusBuilder.builder().markerType(IModBusEvent.class).allowPerPhasePost().build();
	private final Class<?> entry;

	TestContainer(IModInfo info, Class<?> entry) {
		super(info);
		this.entry = entry;
	}

	@Override
	public IEventBus getEventBus() {
		return bus;
	}

	@Override
	protected void constructMod() {
		try {
			entry.getConstructor(IEventBus.class).newInstance(bus);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(getModId() + " can't be made", e);
		}
	}
}
