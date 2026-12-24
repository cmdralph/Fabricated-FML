package io.github.cmdralph.fabricatedfml.core.forge.stub;

import java.util.HashMap;
import java.util.Map;

/** One list for each class that is asked about, which names that class. */
public final class EventListenerHelper {
	private static final Map<Class<?>, ListenerList> LISTS = new HashMap<>();

	private EventListenerHelper() {
	}

	public static ListenerList getListenerList(Class<?> type) {
		ListenerList list = LISTS.get(type);
		if (list == null) LISTS.put(type, list = new ListenerList(type));
		return list;
	}
}
