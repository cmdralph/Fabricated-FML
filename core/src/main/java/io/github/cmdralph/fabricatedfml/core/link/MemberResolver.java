package io.github.cmdralph.fabricatedfml.core.link;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;

/** Member resolution and access control as in the JVM specification, 5.4.3 and 5.4.4. Thread-safe. */
final class MemberResolver {
	static final String OBJECT = "java/lang/Object";

	/** A resolved member and the class that declares it. */
	record Found(String declaring, int access, boolean added) {
		boolean has(int flag) {
			return (access & flag) != 0;
		}
	}

	/**
	 * With neither a member nor a missing supertype, the member is definitely not there.
	 *
	 * @param isUnknown whether there are more supertypes or members than were looked at, so that nothing can be said
	 */
	record Lookup(Found found, String missingSupertype, boolean isUnknown) {
		private static final Lookup UNKNOWN = new Lookup(null, null, true);

		private static Lookup of(Found found) {
			return new Lookup(found, null, false);
		}

		private static Lookup nothingIn(Hierarchy hierarchy) {
			return new Lookup(null, hierarchy.missing(), hierarchy.isCut());
		}
	}

	private record Query(String owner, String member) {
	}

	/** How many types the kept hierarchies may list together; real ones list a few dozen each. */
	private static final int MAX_KEPT = 1 << 20;

	private final ClassIndex world;
	private final AtomicInteger kept = new AtomicInteger();
	private final Map<String, Hierarchy> hierarchies = new ConcurrentHashMap<>();
	private final Map<String, Hierarchy> widened = new ConcurrentHashMap<>();
	private final Map<Query, Lookup> methods = new ConcurrentHashMap<>();
	private final Map<Query, Lookup> fields = new ConcurrentHashMap<>();

	MemberResolver(ClassIndex world) {
		this.world = world;
	}

	ClassInfo info(String name) {
		return world.get(name);
	}

	/** {@code null} if the class is not there. */
	Hierarchy hierarchy(String name) {
		Hierarchy hierarchy = hierarchies.get(name);
		if (hierarchy != null) return hierarchy;
		ClassInfo info = world.get(name);
		if (info == null) return null;
		hierarchy = Hierarchy.of(name, info, world::get);
		keep(name, hierarchy, hierarchies);
		return hierarchy;
	}

	/** Past the limit they are built each time: thousands of classes in one long chain don't fit in memory all at once. */
	private void keep(String name, Hierarchy hierarchy, Map<String, Hierarchy> in) {
		int size = hierarchy.chain().size() + hierarchy.interfaces().size();
		if (kept.get() < MAX_KEPT && kept.addAndGet(size) <= MAX_KEPT) in.putIfAbsent(name, hierarchy);
	}

	/** With what only mixins give to a hierarchy's types; the same where that is nothing. */
	Hierarchy widened(Hierarchy hierarchy) {
		return hierarchy.widened(world);
	}

	/** @param own the hierarchy of the class {@code name} */
	private Hierarchy widened(String name, Hierarchy own) {
		Hierarchy hierarchy = widened.get(name);
		if (hierarchy != null) return hierarchy;
		hierarchy = widened(own);
		keep(name, hierarchy, widened);
		return hierarchy;
	}

	/** The hierarchy of a class that is being checked. */
	Hierarchy checked(String name) {
		Hierarchy hierarchy = hierarchy(name);
		if (hierarchy == null) throw new IllegalArgumentException("The world does not hold the class to check, or cannot read it: " + name);
		return hierarchy;
	}

	/** The method {@code name(args)ret} as resolved on {@code owner}, a class that is there. */
	Lookup method(String owner, String member) {
		return methods.computeIfAbsent(new Query(owner, member), this::findMethod);
	}

	/** A method that {@code owner} itself must declare, as a constructor must. */
	Lookup declared(String owner, String member) {
		ClassInfo info = info(owner);
		Found found = in(owner, info, member);
		return found == null && info.isPartial() ? Lookup.UNKNOWN : Lookup.of(found);
	}

	/** The field {@code name:desc} as resolved on {@code owner}, a class that is there. */
	Lookup field(String owner, String member) {
		return fields.computeIfAbsent(new Query(owner, member), this::findField);
	}

	private static Found in(String name, ClassInfo info, String member) {
		Integer access = info.methodAccess(member);
		return access == null ? null : new Found(name, access, info.added().contains(member));
	}

	private Lookup findMethod(Query query) {
		Hierarchy own = hierarchy(query.owner());
		Lookup found = findMethod(own, query);
		// One of an interface that a mixin gives comes before what another only declares.
		if (found.found() != null && !(found.found().has(Opcodes.ACC_ABSTRACT) && own.interfaces().containsKey(found.found().declaring()))) return found;
		Hierarchy wide = widened(query.owner(), own);
		// Here it is only declared at most, and what isn't looked into may have its code.
		if (wide == own) return found.found() != null && own.isCut() ? Lookup.UNKNOWN : found;
		Lookup more = findMethod(wide, query);
		return wide.isCut() && (more.found() == null || more.found().has(Opcodes.ACC_ABSTRACT)) ? Lookup.UNKNOWN : more;
	}

	private Lookup findMethod(Hierarchy hierarchy, Query query) {
		String member = query.member();
		if ((hierarchy.self().access() & Opcodes.ACC_INTERFACE) != 0) {
			Found own = in(query.owner(), hierarchy.self(), member);
			if (own != null) return Lookup.of(own);
			if (hierarchy.self().isPartial()) return Lookup.UNKNOWN;
			ClassInfo object = world.get(OBJECT);
			Found found = object == null ? null : in(OBJECT, object, member);
			if (found != null && found.has(Opcodes.ACC_PUBLIC) && !found.has(Opcodes.ACC_STATIC)) return Lookup.of(found);
		} else {
			for (Hierarchy.Type type : hierarchy.chain()) {
				Found found = in(type.name(), type.info(), member);
				if (found != null) return Lookup.of(found);
				if (type.info().isPartial()) return Lookup.UNKNOWN;
			}
		}
		List<Hierarchy.Type> specific = hierarchy.maximallySpecific(member);
		if (specific.isEmpty()) return Lookup.nothingIn(hierarchy);
		List<Hierarchy.Type> concrete = specific.stream()
				.filter(type -> (type.info().methodAccess(member) & Opcodes.ACC_ABSTRACT) == 0).toList();
		Hierarchy.Type chosen = concrete.size() == 1 ? concrete.get(0) : specific.get(0);
		return Lookup.of(in(chosen.name(), chosen.info(), member));
	}

	/** The class's own fields, then each superinterface's in order, then the superclass's. */
	private Lookup findField(Query query) {
		Hierarchy own = hierarchy(query.owner());
		Lookup found = findField(own, query);
		if (found.isUnknown() || found.found() != null && isNearest(query.owner(), found.found())) return found;
		Hierarchy wide = widened(query.owner(), own);
		if (wide == own) return found;
		return wide.isCut() ? Lookup.UNKNOWN : findField(wide, query);
	}

	/** One of an interface that a mixin gives comes before a superclass's, which makes a difference where not all may read that. */
	private static boolean isNearest(String owner, Found field) {
		return field.declaring().equals(owner) || field.has(Opcodes.ACC_PUBLIC) && field.has(Opcodes.ACC_STATIC);
	}

	private static Lookup findField(Hierarchy hierarchy, Query query) {
		Set<String> seen = new HashSet<>();
		for (Hierarchy.Type type : hierarchy.chain()) {
			Deque<Hierarchy.Type> stack = new ArrayDeque<>(List.of(type));
			while (!stack.isEmpty()) {
				Hierarchy.Type next = stack.pop();
				ClassInfo info = next.info();
				Integer access = info.fieldAccess(query.member());
				if (access != null) return Lookup.of(new Found(next.name(), access, info.added().contains(query.member())));
				if (info.isPartial()) return Lookup.UNKNOWN;
				for (int i = info.interfaces().size() - 1; i >= 0; i--) {
					String name = info.interfaces().get(i);
					ClassInfo above = hierarchy.interfaces().get(name);
					if (above != null && seen.add(name)) stack.push(new Hierarchy.Type(name, above));
				}
			}
		}
		return Lookup.nothingIn(hierarchy);
	}

	static boolean samePackage(String first, String second) {
		int slash = first.lastIndexOf('/');
		return slash == second.lastIndexOf('/') && first.regionMatches(0, second, 0, slash + 1);
	}

	static boolean classAccessible(String from, String target, ClassInfo info) {
		return (info.access() & Opcodes.ACC_PUBLIC) != 0 || samePackage(from, target);
	}

	/**
	 * Whether the class {@code from} may use a member.
	 *
	 * @param from  the hierarchy of the class whose code uses it
	 * @param owner the class the code names
	 */
	boolean accessible(Hierarchy from, String owner, Found member) {
		if (member.has(Opcodes.ACC_PUBLIC)) return true;
		String name = from.chain().get(0).name();
		String declaring = member.declaring();
		if (member.has(Opcodes.ACC_PRIVATE)) {
			return declaring.equals(name) || nestHost(name, from.self()).equals(nestHost(declaring, world.get(declaring)));
		}
		if (samePackage(name, declaring)) return true;
		if (!member.has(Opcodes.ACC_PROTECTED) || !mayExtend(from, declaring)) return false;
		if (member.has(Opcodes.ACC_STATIC)) return true;
		Hierarchy named = hierarchy(owner);
		return mayExtend(from, owner) || named != null && mayExtend(named, name);
	}

	/** True also where a missing superclass leaves it open: that class is what gets reported. */
	private static boolean mayExtend(Hierarchy hierarchy, String superclass) {
		if (hierarchy.extendsClass(superclass)) return true;
		return hierarchy.chain().get(hierarchy.chain().size() - 1).info().superName() != null && (hierarchy.missing() != null || hierarchy.isCut());
	}

	private String nestHost(String name, ClassInfo info) {
		String host = info.nestHost();
		if (host == null || !samePackage(host, name)) return name;
		ClassInfo hostInfo = world.get(host);
		return hostInfo != null && (hostInfo.isPartial() || hostInfo.nestMembers().contains(name)) ? host : name;
	}
}
