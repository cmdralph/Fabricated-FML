package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The problems of one config, and whether each is certain to stop the game. */
final class Findings {
	/** What Mixin does where it finds something wrong. */
	enum Failure {
		/** An {@code InvalidMixinException} before anything is applied: fatal in a required config, otherwise Mixin leaves the mixin out. */
		MIXIN,
		/** The same with a part of the mixin already in its target, where that stays. */
		APPLYING,
		/** An injection count that isn't met, or a target the JVM refuses then: an error whatever the config says. */
		INJECTION,
		/** Logged, or nothing at all. */
		WARNING
	}

	private static final int LIMIT = 500;
	private static final int MESSAGE_LENGTH = 600;

	private final String config;
	private final boolean required;
	private final boolean plugin;
	private final Set<MixinProblem> problems = new LinkedHashSet<>();
	/** The mixins, each with its target, that Mixin logs and leaves out. */
	private final Set<List<String>> leftOut = new HashSet<>();

	Findings(String config, boolean required, boolean plugin) {
		this.config = config;
		this.required = required;
		this.plugin = plugin;
	}

	void add(Failure failure, String mixin, String target, String message) {
		add(failure, mixin, target, message, null);
	}

	/** @param doubt why this may not happen, or {@code null} where it is certain */
	void add(Failure failure, String mixin, String target, String message, String doubt) {
		if (failure == Failure.MIXIN && !required && doubt == null && leftOut.size() < LIMIT) leftOut.add(List.of(mixin, target));
		boolean fatal = failure == Failure.INJECTION || (failure == Failure.MIXIN || failure == Failure.APPLYING) && required;
		String reason = fatal && doubt == null && plugin ? "the config's plugin may skip the mixin" : doubt;
		boolean broken = fatal && reason == null;
		// A hostile jar must not fill memory with problems; the ones that matter are kept longer.
		if (problems.size() >= (broken ? LIMIT * 2 : LIMIT)) return;
		String text = reason == null ? message : message + " (not certain: " + reason + ")";
		problems.add(new MixinProblem(broken, config, mixin, target, clip(text)));
	}

	/** Adds what the JVM has against the target once the mixin is in it. All else about the two has to be known. */
	void addForJvm(String mixin, String target, String message) {
		add(Failure.INJECTION, mixin, target, message, leftOut.contains(List.of(mixin, target)) ? "Mixin leaves the mixin out" : null);
	}

	List<MixinProblem> problems() {
		return List.copyOf(problems);
	}

	static String clip(String text) {
		return text.length() <= MESSAGE_LENGTH ? text : text.substring(0, MESSAGE_LENGTH) + "...";
	}
}
