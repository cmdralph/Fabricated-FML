package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProblem;

/**
 * One mixin of ours looked at by core's probe, the check that a launch makes of the platform's mods' mixins, against one
 * form of a class at a time, and what of that is a fault here.
 */
final class MixinTrial {
	private static final String NAME = "trial.mixins.json";
	/** Core doubts a member that is missing and has a {@code $} in its name; of ours, what adds it is known. */
	private static final Pattern OURS = Pattern.compile("(field|method) [\\w.;/]*ffml\\$");

	/** @param unchecked what can't be told */
	record Outcome(Set<String> faults, Set<String> unchecked) {
	}

	private final ShippedMixins.Mixin mixin;
	private final MixinProbe probe;
	private final HandlerLocals locals;

	/**
	 * @param base  the game and all beside it
	 * @param files what the mixin's jar holds
	 */
	MixinTrial(ShippedMixins.Mixin mixin, ClassBytesSource base, ClassFiles files, boolean client) {
		this.mixin = mixin;
		byte[] config = ShippedMixins.alone(mixin);
		probe = new MixinProbe(base, List.of(NAME), path -> {
			try {
				return path.equals(NAME) ? config : files.file(path);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}, client, MixinProbe.WORK);
		locals = HandlerLocals.of(mixin.data());
	}

	/** The classes it goes into. */
	Set<String> targets() {
		return probe.targets();
	}

	/** @param world the game as it is when the mixin is applied */
	Outcome look(String target, ClassIndex world) {
		Set<String> faults = new LinkedHashSet<>();
		Set<String> unchecked = new LinkedHashSet<>();
		MixinProbe.Look look = probe.look(target, world);
		if (!look.complete()) unchecked.add("there is too much in it to look through");
		for (MixinProblem problem : look.problems()) {
			if (!problem.target().isEmpty() && !problem.target().equals(target)) continue;
			String message = problem.message();
			boolean isDoubted = message.contains("(not certain:") && !(message.contains("its name suggests") && OURS.matcher(message).find());
			if (isDoubted || message.contains("not checked")) unchecked.add(message);
			// The rest is what an injector with require = 0 may do.
			else if (problem.broken() || message.contains("its name suggests") || message.contains("Mixin leaves it out")) faults.add(message);
		}
		points(look.points(), faults, unchecked);
		locals.check(target, world, look.points(), faults, unchecked);
		return new Outcome(faults, unchecked);
	}

	/** What core's probe notes of each injector, and judges only by comparing: variables that aren't there. */
	private void points(Map<MixinProbe.Key, MixinProbe.Point> points, Set<String> faults, Set<String> unchecked) {
		points.forEach((key, point) -> {
			// A method that the mixin puts into the class has no handler's name.
			if (key.handler().isEmpty()) return;
			String handler = key.handler().substring(0, key.handler().indexOf('('));
			if (key.method().isEmpty()) {
				unchecked.add("which methods " + handler + " goes into can't be told");
			} else if (point.kind() == MixinProbe.Kind.WHOLE) {
				unchecked.add("which instructions or variables " + handler + " takes of " + key.method() + " can't be told");
			} else if (point.kind() == MixinProbe.Kind.LOCAL || point.kind() == MixinProbe.Kind.NAMED) {
				// Core numbers the points of a handler's parameters apart, in the thousands.
				String what = locals.called(key.handler(), key.index() % 1000) + " of " + handler
						+ " is not there, or not the only one of its type, in " + key.method();
				if (point.missing()) faults.add(what);
				else if (point.seen().stream().anyMatch(List::isEmpty)) unchecked.add(what + ", as far as the types of its variables are known");
			}
		});
	}

	ShippedMixins.Mixin mixin() {
		return mixin;
	}
}
