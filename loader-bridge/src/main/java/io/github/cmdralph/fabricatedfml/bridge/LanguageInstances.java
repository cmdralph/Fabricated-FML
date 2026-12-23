package io.github.cmdralph.fabricatedfml.bridge;

import java.lang.reflect.InvocationTargetException;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Keeps what a jar's mod language does to its own mods. The platform's loader catches nothing of it: what a language
 * loader throws there ends the launch, and one that isn't there takes every mod with it.
 */
public final class LanguageInstances {
	private LanguageInstances() {
	}

	/**
	 * The loader of a language the launch chose.
	 *
	 * @param service the interface the platform knows it by
	 * @param standIn what takes its place when it can't be made, or isn't what was read from its jar, against which the
	 *                mods were checked; it gets why
	 */
	public static <T> T make(LaunchState.Language language, Class<T> service, ClassLoader classes, Function<T, String> name, Function<T, String> version,
			Function<Throwable, T> standIn) {
		try {
			T made = Class.forName(language.provider(), true, classes).asSubclass(service).getConstructor().newInstance();
			String said = name.apply(made) + " " + version.apply(made);
			String read = language.name() + " " + language.version();
			if (!said.equals(read)) throw new IllegalStateException("it says it is " + said + ", but was read as " + read);
			return made;
		} catch (Throwable e) {
			return standIn.apply(thrown(e));
		}
	}

	/**
	 * A call into a language loader.
	 *
	 * @param passed what the platform catches itself
	 * @param failed gives the result when the call throws anything else, whether it declares that or not
	 */
	public static <R> R call(Supplier<R> call, Class<? extends RuntimeException> passed, Function<Throwable, R> failed) {
		try {
			return call.get();
		} catch (Throwable e) {
			if (passed.isInstance(e)) throw passed.cast(e);
			return failed.apply(thrown(e));
		}
	}

	/** What was thrown first: reflection and the initializers of classes, one in another, wrap it. That memory ran out is nobody's fault. */
	private static Throwable thrown(Throwable caught) {
		Throwable thrown = caught;
		while ((thrown instanceof InvocationTargetException || thrown instanceof ExceptionInInitializerError) && thrown.getCause() != null) {
			thrown = thrown.getCause();
		}
		if (thrown instanceof OutOfMemoryError full) throw full;
		return thrown;
	}
}
