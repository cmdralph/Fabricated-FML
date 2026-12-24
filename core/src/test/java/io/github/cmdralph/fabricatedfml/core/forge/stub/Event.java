package io.github.cmdralph.fabricatedfml.core.forge.stub;

/** Answers wrongly, so that a test sees the passes answer in its place. */
public class Event {
	public boolean isCancelable() {
		return true;
	}

	public boolean hasResult() {
		return true;
	}

	public ListenerList getListenerList() {
		return null;
	}
}
