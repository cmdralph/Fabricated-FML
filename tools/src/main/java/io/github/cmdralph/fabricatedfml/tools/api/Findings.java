package io.github.cmdralph.fabricatedfml.tools.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.link.LinkProblem;

/** The problems of the API's classes, counted and grouped. The same problems give the same text, whatever their order. */
final class Findings {
	private static final int LARGEST = 20;

	/** Whose gap a reference meets. */
	enum Target {
		/** The game's classes, which lack what the platform's patches add. */
		GAME,
		/** The platform's own pieces. */
		PLATFORM,
		/** Libraries, among them ones that are not installed. */
		LIBRARIES
	}

	enum Cause {
		MISSING_CLASS("missingClass"),
		MISSING_MEMBER("missingMember"),
		NOT_ACCESSIBLE("notAccessible"),
		WRONG_KIND("wrongKind"),
		/** A final class extended or a final method overridden. */
		FINAL("final"),
		/** An abstract method nothing implements. */
		UNIMPLEMENTED("unimplemented");

		private final String key;

		Cause(String key) {
			this.key = key;
		}

		private static Cause of(LinkProblem.Kind kind) {
			return switch (kind) {
				case MISSING_CLASS, MISSING_SUPERTYPE -> MISSING_CLASS;
				case MISSING_METHOD, MISSING_FIELD -> MISSING_MEMBER;
				case NOT_ACCESSIBLE -> NOT_ACCESSIBLE;
				case INCOMPATIBLE_CLASS -> WRONG_KIND;
				case FINAL_SUPERTYPE, OVERRIDES_FINAL -> FINAL;
				case ABSTRACT_METHOD -> UNIMPLEMENTED;
			};
		}
	}

	/** One thing that is referred to. */
	private record Reference(LinkProblem.Kind kind, Target target, String owner, String member) {
	}

	private static final class Uses {
		private int count;
		private String example;

		private void add(String user) {
			count++;
			if (example == null || user.compareTo(example) < 0) example = user;
		}
	}

	/** References with one cause and one package (for missing classes) or owner. */
	private record Group(Cause cause, Target target, String name) {
	}

	private static final class Size {
		private int references;
		private final Set<String> things = new HashSet<>();
		private Reference top;
		private int topUses;
	}

	private static final Comparator<Reference> REFERENCES = Comparator.<Reference, String>comparing(Reference::owner)
			.thenComparing(Reference::member, Comparator.nullsFirst(Comparator.naturalOrder()))
			.thenComparing(Reference::kind).thenComparing(Reference::target);

	private final ClassIndex world;
	private final Inputs inputs;
	/** The name a game class goes by in the platform's own jars. */
	private final UnaryOperator<String> platformName;
	/** What the names of our own classes start with; null where none are looked for. */
	private final String own;
	/** What classes of ours can't resolve, each as {@code where -> what}. */
	private final Set<String> fromOwn = new TreeSet<>();
	private final Set<LinkProblem> seen = new HashSet<>();
	private final Map<Reference, Uses> references = new TreeMap<>(REFERENCES);

	Findings(ClassIndex world, Inputs inputs, UnaryOperator<String> platformName, String own) {
		this.own = own;
		this.world = world;
		this.inputs = inputs;
		this.platformName = platformName;
	}

	void add(List<LinkProblem> problems) {
		for (LinkProblem problem : problems) {
			if (!seen.add(problem)) continue;
			if (own != null && problem.referencingClass().startsWith(own)) {
				fromOwn.add(problem.in() + " -> " + problem.owner() + (problem.member() == null ? "" : " " + problem.member()));
			}
			references.computeIfAbsent(new Reference(problem.kind(), target(problem), problem.owner(), problem.member()), key -> new Uses())
					.add(problem.in());
		}
	}

	/**
	 * A member that a class lacks, or a method it leaves abstract, is the game's gap if the class is or extends one of the
	 * game's, whoever the class is: the patched game is where it would come from.
	 */
	private Target target(LinkProblem problem) {
		Cause cause = Cause.of(problem.kind());
		if (cause == Cause.MISSING_MEMBER && extendsGame(problem.owner())) return Target.GAME;
		if (cause == Cause.UNIMPLEMENTED && extendsGame(problem.referencingClass())) return Target.GAME;
		return origin(problem.owner());
	}

	private Target origin(String name) {
		if (inputs.game().containsKey(name)) return Target.GAME;
		if (inputs.api().containsKey(name) || inputs.platform().containsKey(name)) return Target.PLATFORM;
		if (inputs.libraries().containsKey(name)) return Target.LIBRARIES;
		if (name.startsWith("net/minecraft/") || name.startsWith("com/mojang/")) return Target.GAME;
		if (name.startsWith("net/neoforged/") || name.startsWith("net/minecraftforge/") || name.startsWith("cpw/mods/")) return Target.PLATFORM;
		return Target.LIBRARIES;
	}

	private boolean extendsGame(String name) {
		List<String> queue = new ArrayList<>(List.of(name));
		Set<String> visited = new HashSet<>(queue);
		for (int i = 0; i < queue.size(); i++) {
			if (inputs.game().containsKey(queue.get(i))) return true;
			List<String> supertypes = world.supertypes(queue.get(i));
			if (supertypes == null) continue;
			for (String each : supertypes) {
				if (visited.add(each)) queue.add(each);
			}
		}
		return false;
	}

	/** Totals over some of the references: how often, and how many different classes and members. */
	private Map<String, Object> totals(Predicate<Reference> wanted) {
		int count = 0;
		Set<String> classes = new HashSet<>();
		Set<String> members = new HashSet<>();
		for (Map.Entry<Reference, Uses> each : references.entrySet()) {
			Reference reference = each.getKey();
			if (!wanted.test(reference)) continue;
			count += each.getValue().count;
			if (Cause.of(reference.kind()) == Cause.MISSING_CLASS) classes.add(reference.owner());
			if (Cause.of(reference.kind()) == Cause.MISSING_MEMBER) members.add(reference.owner() + "." + reference.member());
		}
		Map<String, Object> totals = new LinkedHashMap<>();
		totals.put("references", count);
		totals.put("missingClasses", classes.size());
		totals.put("missingMembers", members.size());
		return totals;
	}

	private List<Map.Entry<Group, Size>> groups() {
		Map<Group, Size> groups = new LinkedHashMap<>();
		references.forEach((reference, uses) -> {
			Cause cause = Cause.of(reference.kind());
			String name = cause == Cause.MISSING_CLASS ? packageOf(reference.owner()) : reference.owner();
			Size size = groups.computeIfAbsent(new Group(cause, reference.target(), name), key -> new Size());
			size.references += uses.count;
			size.things.add(cause == Cause.MISSING_CLASS ? reference.owner() : String.valueOf(reference.member()));
			if (uses.count > size.topUses) {
				size.top = reference;
				size.topUses = uses.count;
			}
		});
		return groups.entrySet().stream().sorted(Comparator.<Map.Entry<Group, Size>>comparingInt(each -> -each.getValue().references)
				.thenComparing(each -> each.getKey().cause())
				.thenComparing(each -> each.getKey().name())
				.thenComparing(each -> each.getKey().target())).toList();
	}

	private static String packageOf(String name) {
		return name.substring(0, Math.max(name.lastIndexOf('/'), 0));
	}

	private static String key(Target target) {
		return target.name().toLowerCase(Locale.ROOT);
	}

	/** Adds {@code forgeOwner} where the platform's own jars call the class something else. */
	private void putOwner(Map<String, Object> entry, String owner) {
		entry.put("owner", owner);
		String other = platformName.apply(owner);
		if (!other.equals(owner)) entry.put("forgeOwner", other);
	}

	/** @param header what was checked, put before the counts */
	Map<String, Object> toJson(Map<String, Object> header) {
		Map<String, Object> totals = new LinkedHashMap<>(totals(reference -> true));
		Map<String, Object> byTarget = new LinkedHashMap<>();
		for (Target target : Target.values()) byTarget.put(key(target), totals(reference -> reference.target() == target));
		totals.put("byTarget", byTarget);
		Map<String, Object> byCause = new LinkedHashMap<>();
		for (Cause cause : Cause.values()) byCause.put(cause.key, totals(reference -> Cause.of(reference.kind()) == cause).get("references"));
		totals.put("byCause", byCause);

		Map<String, List<Object>> causes = new LinkedHashMap<>();
		for (Cause cause : Cause.values()) causes.put(cause.key, new ArrayList<>());
		for (Map.Entry<Group, Size> each : groups()) {
			Group group = each.getKey();
			Map<String, Object> entry = new LinkedHashMap<>();
			if (group.cause() == Cause.MISSING_CLASS) entry.put("package", group.name());
			else putOwner(entry, group.name());
			entry.put("target", key(group.target()));
			entry.put("references", each.getValue().references);
			entry.put(group.cause() == Cause.MISSING_CLASS ? "classes" : "members", each.getValue().things.size());
			causes.get(group.cause().key).add(entry);
		}

		List<Object> listed = references.entrySet().stream()
				.sorted(Comparator.comparingInt((Map.Entry<Reference, Uses> each) -> -each.getValue().count)
						.thenComparing(Map.Entry.comparingByKey(REFERENCES)))
				.<Object>map(each -> {
					Reference reference = each.getKey();
					Map<String, Object> entry = new LinkedHashMap<>();
					entry.put("kind", reference.kind().name());
					entry.put("target", key(reference.target()));
					putOwner(entry, reference.owner());
					entry.put("member", reference.member());
					entry.put("uses", each.getValue().count);
					entry.put("example", each.getValue().example);
					return entry;
				}).toList();

		Map<String, Object> json = new LinkedHashMap<>(header);
		json.put("totals", totals);
		if (own != null) json.put("own", List.copyOf(fromOwn));
		json.put("causes", causes);
		json.put("references", listed);
		return json;
	}

	String toMarkdown(Map<String, Object> header) {
		StringBuilder text = new StringBuilder("# Unresolved references of the ").append(header.get("platform")).append(" API\n\n");
		text.append("API jar ").append(code(String.valueOf(header.get("api")))).append(", ").append(header.get("classesChecked"))
				.append(" classes checked, ").append(header.get("classesSkipped")).append(" mixins skipped.\n\n");
		text.append("| Into | References | Missing classes | Missing members |\n|---|---|---|---|\n");
		for (Target target : Target.values()) row(text, key(target), totals(reference -> reference.target() == target));
		row(text, "all", totals(reference -> true));
		text.append("\n| Cause | References |\n|---|---|\n");
		for (Cause cause : Cause.values()) {
			text.append("| ").append(cause.key).append(" | ").append(totals(reference -> Cause.of(reference.kind()) == cause).get("references"))
					.append(" |\n");
		}
		text.append("\nThe ").append(LARGEST).append(" largest groups:\n\n");
		text.append("| Cause | Package or owner | Into | References | Distinct | Most used |\n|---|---|---|---|---|---|\n");
		groups().stream().limit(LARGEST).forEach(each -> {
			Group group = each.getKey();
			Reference top = each.getValue().top;
			String most = top.member() == null ? top.owner() : top.member();
			text.append("| ").append(group.cause().key).append(" | ").append(code(platformName.apply(group.name()))).append(" | ")
					.append(key(group.target())).append(" | ").append(each.getValue().references).append(" | ")
					.append(each.getValue().things.size()).append(" | ").append(code(most)).append(" |\n");
		});
		return text.toString();
	}

	private static void row(StringBuilder text, String name, Map<String, Object> totals) {
		text.append("| ").append(name).append(" | ").append(totals.get("references")).append(" | ").append(totals.get("missingClasses"))
				.append(" | ").append(totals.get("missingMembers")).append(" |\n");
	}

	/** Names come from jars and must not end their cell or their code span. */
	private static String code(String name) {
		return '`' + name.replaceAll("\\p{Cntrl}", "?").replace('`', '\'').replace("|", "\\|") + '`';
	}

	/** The totals in a line, for the terminal. */
	String summary() {
		Map<String, Object> all = totals(reference -> true);
		List<String> parts = new ArrayList<>();
		for (Target target : Target.values()) parts.add(key(target) + " " + totals(reference -> reference.target() == target).get("references"));
		return all.get("references") + " unresolved references (" + String.join(", ", parts) + "), " + all.get("missingClasses")
				+ " missing classes, " + all.get("missingMembers") + " missing members";
	}
}
