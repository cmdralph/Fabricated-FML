package io.github.cmdralph.fabricatedfml.core.link;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Counts the problems of many classes, for coverage reports. The order they are added in changes nothing. Thread-safe. */
public final class LinkSummary {
	private static final int EXAMPLES = 5;

	private record Group(LinkProblem.Kind kind, String owner, String member) {
	}

	private record Referenced(Group group, TreeSet<String> classes) {
	}

	private static final Comparator<Referenced> ORDER = Comparator.<Referenced>comparingInt(each -> -each.classes().size())
			.thenComparing(each -> each.group().owner())
			.thenComparing(each -> each.group().member(), Comparator.nullsFirst(Comparator.naturalOrder()))
			.thenComparing(each -> each.group().kind());

	private final Set<LinkProblem> seen = new HashSet<>();
	private final Map<Group, TreeSet<String>> groups = new LinkedHashMap<>();
	private final Map<LinkProblem.Kind, Integer> kinds = new EnumMap<>(LinkProblem.Kind.class);
	private final Map<String, Integer> packages = new TreeMap<>();

	public synchronized void add(List<LinkProblem> problems) {
		for (LinkProblem problem : problems) {
			if (!seen.add(problem)) continue;
			groups.computeIfAbsent(new Group(problem.kind(), problem.owner(), problem.member()), key -> new TreeSet<>())
					.add(problem.referencingClass());
			kinds.merge(problem.kind(), 1, Integer::sum);
			packages.merge(packageOf(problem.owner()), 1, Integer::sum);
		}
	}

	private static String packageOf(String owner) {
		return owner.substring(0, Math.max(owner.lastIndexOf('/'), 0));
	}

	private List<Referenced> ordered() {
		return groups.entrySet().stream().map(entry -> new Referenced(entry.getKey(), entry.getValue())).sorted(ORDER).toList();
	}

	private List<Map.Entry<String, Integer>> byPackage() {
		return packages.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
				.thenComparing(Map.Entry.comparingByKey())).toList();
	}

	/**
	 * {@code total} and {@code kinds} count problems, each reference from one method once; {@code groups} count the classes
	 * that refer to one thing; {@code packages} count problems by the package of what is referred to.
	 */
	public synchronized Map<String, Object> toJson() {
		Map<String, Object> totals = new LinkedHashMap<>();
		kinds.forEach((kind, count) -> totals.put(kind.name(), count));
		List<Object> listed = new ArrayList<>();
		for (Referenced each : ordered()) {
			Map<String, Object> group = new LinkedHashMap<>();
			group.put("kind", each.group().kind().name());
			group.put("owner", each.group().owner());
			group.put("member", each.group().member());
			group.put("classes", each.classes().size());
			group.put("examples", each.classes().stream().limit(EXAMPLES).toList());
			listed.add(group);
		}
		Map<String, Object> owners = new LinkedHashMap<>();
		for (Map.Entry<String, Integer> entry : byPackage()) owners.put(entry.getKey(), entry.getValue());
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("total", seen.size());
		json.put("kinds", totals);
		json.put("groups", listed);
		json.put("packages", owners);
		return json;
	}

	/** Tables of the kinds, and of the {@code top} most referenced things and owner packages. */
	public synchronized String toMarkdown(int top) {
		StringBuilder text = new StringBuilder("Link problems: ").append(seen.size()).append("\n\n| Kind | Problems |\n|---|---|\n");
		kinds.forEach((kind, count) -> text.append("| ").append(kind.name()).append(" | ").append(count).append(" |\n"));
		text.append("\n| Kind | Referred to | Classes | Example |\n|---|---|---|---|\n");
		ordered().stream().limit(top).forEach(each -> {
			Group group = each.group();
			String target = group.member() == null ? group.owner() : group.owner() + "." + group.member();
			text.append("| ").append(group.kind().name()).append(" | ").append(code(target)).append(" | ")
					.append(each.classes().size()).append(" | ").append(code(each.classes().first())).append(" |\n");
		});
		text.append("\n| Package | Problems |\n|---|---|\n");
		byPackage().stream().limit(top)
				.forEach(entry -> text.append("| ").append(code(entry.getKey())).append(" | ").append(entry.getValue()).append(" |\n"));
		return text.toString();
	}

	/** Names come from untrusted files and must not end their cell or their code span. */
	private static String code(String name) {
		return '`' + name.replaceAll("\\p{Cntrl}", "?").replace('`', '\'').replace("|", "\\|") + '`';
	}
}
