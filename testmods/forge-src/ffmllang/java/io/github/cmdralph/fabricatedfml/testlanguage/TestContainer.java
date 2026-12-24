package io.github.cmdralph.fabricatedfml.testlanguage;

import net.minecraftforge.eventbus.api.BusBuilder;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModLoadingStage;
import net.minecraftforge.fml.event.IModBusEvent;
import net.minecraftforge.forgespi.language.IModInfo;
import org.jetbrains.annotations.Nullable;

/** A mod of {@link TestLanguage}. */
final class TestContainer extends ModContainer {
	private final IEventBus bus = BusBuilder.builder().setTrackPhases(false).markerType(IModBusEvent.class).useModLauncher().build();
	private final Class<?> entry;
	private @Nullable Object mod;

	TestContainer(IModInfo info, Class<?> entry) {
		super(info);
		this.entry = entry;
		activityMap.put(ModLoadingStage.CONSTRUCT, this::construct);
		// The loading context of the language, which this one has none of.
		contextExtension = () -> null;
	}

	private void construct() {
		try {
			mod = entry.getConstructor(IEventBus.class).newInstance(bus);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(getModId() + " can't be made", e);
		}
	}

	@Override
	public boolean matches(Object other) {
		return other == mod;
	}

	@Override
	public Object getMod() {
		return mod;
	}

	@Override
	protected <T extends Event & IModBusEvent> void acceptEvent(T event) {
		bus.post(event);
	}
}
