package io.github.cmdralph.fabricatedfml.core.forge.stub;

/** As Forge's, whose method only a subclass that a transformer made can answer. */
public abstract class CapabilityToken<T> {
	protected final String getType() {
		throw new IllegalStateException("This will be implemented by a transformer");
	}

	@Override
	public String toString() {
		return "CapabilityToken[" + getType() + "]";
	}
}
