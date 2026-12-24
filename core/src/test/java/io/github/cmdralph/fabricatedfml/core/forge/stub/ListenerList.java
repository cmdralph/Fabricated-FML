package io.github.cmdralph.fabricatedfml.core.forge.stub;

/** Keeps what it was made from. */
public final class ListenerList {
	public final ListenerList parent;
	public final Class<?> of;

	public ListenerList() {
		parent = null;
		of = null;
	}

	public ListenerList(ListenerList parent) {
		this.parent = parent;
		of = null;
	}

	public ListenerList(Class<?> of) {
		parent = null;
		this.of = of;
	}
}
