package io.github.cmdralph.fabricatedfml.core.enums.stub;

public final class EnumProxy<T extends Enum<T>> {
	private final Object[] parameters;
	private T value;

	public EnumProxy(Class<T> type, Object... parameters) {
		this.parameters = parameters;
	}

	public Object getParameter(int index) {
		return parameters[index];
	}

	@SuppressWarnings("unchecked")
	public void setValue(Enum<?> constant) {
		value = (T) constant;
	}

	public T getValue() {
		return value;
	}
}
