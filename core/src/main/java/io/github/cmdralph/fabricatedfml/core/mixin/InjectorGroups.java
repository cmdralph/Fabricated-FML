package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.LinkedHashMap;
import java.util.Map;

import org.objectweb.asm.tree.AnnotationNode;

import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/** {@code @Group}: handlers whose injections into one class are counted together. */
final class InjectorGroups {
	private static final class Group {
		int min = -1;
		int max = -1;
		int injections;
		boolean unknown;
		String doubt;
		String mixin;
	}

	private record Key(String target, String name) {
	}

	private final Map<Key, Group> groups = new LinkedHashMap<>();

	void add(String mixin, String target, String name, AnnotationNode declared, int injections, boolean unknown, String doubt) {
		Group group = groups.computeIfAbsent(new Key(target, name), key -> new Group());
		if (group.mixin == null) group.mixin = mixin;
		group.min = Math.max(group.min, Annotations.number(declared, "min", -1));
		if (group.max < 0) group.max = Annotations.number(declared, "max", -1);
		group.injections += injections;
		group.unknown |= unknown;
		if (group.doubt == null) group.doubt = doubt;
	}

	void validate(Findings findings) {
		groups.forEach((key, group) -> {
			if (group.unknown) return;
			int least = Math.max(group.min, 1);
			String what = "the injector group " + key.name();
			if (group.injections < least) {
				findings.add(Failure.INJECTION, group.mixin, key.target(),
						what + " needs " + least + " injections but its handlers make " + group.injections, group.doubt);
			} else if (group.max >= 0 && group.injections > Math.max(group.max, least)) {
				findings.add(Failure.INJECTION, group.mixin, key.target(),
						what + " allows " + group.max + " injections but its handlers make " + group.injections, group.doubt);
			}
		});
	}
}
