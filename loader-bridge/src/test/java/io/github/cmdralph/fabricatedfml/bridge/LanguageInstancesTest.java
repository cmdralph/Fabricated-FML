package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class LanguageInstancesTest {
	/** What a mod language's class is to the platform. */
	public interface Language {
		String name();

		default String version() {
			return "2";
		}
	}

	public static class Kotlin implements Language {
		@Override
		public String name() {
			return "kotlin";
		}
	}

	public static class BrokenConstructor extends Kotlin {
		public BrokenConstructor() {
			throw new IllegalStateException("no");
		}
	}

	public static class FullConstructor extends Kotlin {
		public FullConstructor() {
			throw new OutOfMemoryError();
		}
	}

	public static class BrokenClass extends Kotlin {
		private static final int FAILED = fail();

		private static int fail() {
			throw new IllegalStateException("no");
		}
	}

	/** One that no other test loads: a class fails to initialize only once. */
	public static class BrokenOnce extends Kotlin {
		private static final int FAILED = fails();

		private static int fails() {
			throw new IllegalStateException("no");
		}
	}

	/** What a Kotlin {@code object} is: one whose class makes it as it is first used. */
	private static final class Helper {
		private static final Object ONLY = make();

		private static Object make() {
			throw new IllegalStateException("no");
		}
	}

	public static class BrokenHelper extends Kotlin {
		public BrokenHelper() {
			Helper.ONLY.hashCode();
		}
	}

	public static class Older extends Kotlin {
		@Override
		public String version() {
			return "1";
		}
	}

	public static class Silent extends Kotlin {
		@Override
		public String version() {
			throw new AbstractMethodError();
		}
	}

	public static class Unrelated {
	}

	private final List<Throwable> problems = new ArrayList<>();

	private Language make(String name, String provider) {
		return LanguageInstances.make(new LaunchState.Language(name, "2", provider), Language.class, getClass().getClassLoader(), Language::name,
				Language::version, problem -> {
					problems.add(problem);
					return () -> "stand-in";
				});
	}

	@Test
	void aLoaderThatIsWhatWasCheckedIsUsed() {
		assertInstanceOf(Kotlin.class, make("kotlin", Kotlin.class.getName()));
		assertEquals(List.of(), problems);
	}

	/** Without it the platform's loader would miss the language, and end the launch for all mods. */
	@Test
	void whateverALoaderDoesAnotherStandsInForIt() {
		List<String> broken = List.of("no.Such", BrokenConstructor.class.getName(), BrokenClass.class.getName(), Unrelated.class.getName(),
				Older.class.getName(), Silent.class.getName());
		for (String provider : broken) assertEquals("stand-in", make("kotlin", provider).name(), provider);
		assertEquals("stand-in", make("scala", Kotlin.class.getName()).name());
		assertEquals(broken.size() + 1, problems.size());
		assertEquals("it says it is kotlin 2, but was read as scala 2", problems.get(broken.size()).getMessage());
	}

	/** The player and the world guard are told what the problem says. */
	@Test
	void whatAConstructorOrItsClassThrowsIsPassedOnItself() {
		make("kotlin", BrokenConstructor.class.getName());
		make("kotlin", LanguageInstancesTest.class.getName() + "$BrokenOnce");
		make("kotlin", BrokenHelper.class.getName());
		assertEquals(List.of("java.lang.IllegalStateException: no", "java.lang.IllegalStateException: no", "java.lang.IllegalStateException: no"),
				problems.stream().map(Throwable::toString).toList());
		assertThrows(OutOfMemoryError.class, () -> make("kotlin", FullConstructor.class.getName()));
	}

	private static <T extends Throwable> void sneak(Throwable thrown) throws T {
		@SuppressWarnings("unchecked")
		T unchecked = (T) thrown;
		throw unchecked;
	}

	private String call(Throwable thrown) {
		return LanguageInstances.call(() -> {
			if (thrown != null) LanguageInstancesTest.<RuntimeException>sneak(thrown);
			return "made";
		}, IllegalStateException.class, problem -> {
			problems.add(problem);
			return "failed";
		});
	}

	@Test
	void whatACallIntoALoaderThrowsEndsThere() {
		assertEquals("made", call(null));
		// A Kotlin method may throw what it doesn't declare.
		for (Throwable thrown : List.of(new IllegalArgumentException(), new NoClassDefFoundError(), new StackOverflowError(), new IOException())) {
			assertEquals("failed", call(thrown));
			assertSame(thrown, problems.get(problems.size() - 1));
		}
	}

	@Test
	void whatFailedInACallIsToldWithoutWhatWrapsIt() {
		assertEquals("failed", call(new ExceptionInInitializerError(new IllegalArgumentException("no"))));
		assertEquals("java.lang.IllegalArgumentException: no", problems.get(0).toString());
	}

	/** The platform's own report of a mod that fails to load, and what no loader is to blame for. */
	@Test
	void thePlatformsOwnErrorsAndFullMemoryPass() {
		assertThrows(IllegalStateException.class, () -> call(new IllegalStateException()));
		assertThrows(OutOfMemoryError.class, () -> call(new OutOfMemoryError()));
		assertThrows(OutOfMemoryError.class, () -> call(new ExceptionInInitializerError(new OutOfMemoryError())));
		assertEquals(List.of(), problems);
	}
}
