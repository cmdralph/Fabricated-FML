package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a mod's classes, with those of the jars in it, do that a trigger can ask about.
 *
 * @param named      every class they refer to
 * @param listened   the classes a listener of theirs takes or is registered for
 * @param members    the classes they use a member of, by the member's name, and a method also by {@code name(args)ret}
 * @param methods    the classes of theirs that declare an overriding method, by {@code name(args)ret}
 * @param supertypes each class of theirs with its superclass and interfaces
 * @param data       what their data files ask of the platform, by {@link DataFiles#trigger}
 * @param mixins     the classes their mixins change
 * @param marks      what their mixins into the platform and their enum constants hit, as the launch writes triggers
 * @param used       the classes their code and supertypes name, as the launch reads them: not annotations or the list of
 *                   nested classes
 */
record ModFacts(String name, Set<String> named, Set<String> listened, Map<String, Set<String>> members, Map<String, Set<String>> methods,
		Map<String, List<String>> supertypes, Set<String> unsupported, Set<String> data, Set<String> mixins,
		Set<String> used, Set<String> marks) {
	ModFacts(String name) {
		this(name, new HashSet<>(), new HashSet<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new java.util.TreeSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>(),
				new HashSet<>());
	}
}
