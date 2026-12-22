package io.github.cmdralph.fabricatedfml.core.link;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;

/** What a class's own declaration can get wrong: its supertypes, the methods it overrides and those it leaves abstract. */
final class ClassChecks {
	private static final int NOT_INHERITED = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;

	private ClassChecks() {
	}

	/** The links to the supertypes the class has itself: what a mixin gives it is checked with the mixin. */
	static void supertypes(MemberResolver resolver, Hierarchy hierarchy, Set<LinkProblem> out) {
		String name = hierarchy.chain().get(0).name();
		ClassInfo info = hierarchy.self();
		if (info.superName() != null) supertype(resolver, name, info.superName(), false, out);
		for (String each : info.ownInterfaces()) supertype(resolver, name, each, true, out);
	}

	private static void supertype(MemberResolver resolver, String name, String supertype, boolean asInterface, Set<LinkProblem> out) {
		ClassInfo info = resolver.info(supertype);
		LinkProblem.Kind kind = null;
		if (info == null) {
			kind = LinkProblem.Kind.MISSING_SUPERTYPE;
		} else if ((info.access() & Opcodes.ACC_INTERFACE) != 0 != asInterface) {
			kind = LinkProblem.Kind.INCOMPATIBLE_CLASS;
		} else if (!asInterface && (info.access() & Opcodes.ACC_FINAL) != 0
				|| info.permittedSubclasses() != null && !info.permittedSubclasses().contains(name)) {
			kind = LinkProblem.Kind.FINAL_SUPERTYPE;
		} else if (!MemberResolver.classAccessible(name, supertype, info)) {
			kind = LinkProblem.Kind.NOT_ACCESSIBLE;
		}
		if (kind != null) out.add(new LinkProblem(kind, name, supertype, null));
	}

	static void finalOverrides(Hierarchy hierarchy, Set<LinkProblem> out) {
		ClassInfo info = hierarchy.self();
		if ((info.access() & Opcodes.ACC_INTERFACE) != 0) return;
		String name = hierarchy.chain().get(0).name();
		for (Map.Entry<String, Integer> method : info.methods().entrySet()) {
			String member = method.getKey();
			if ((method.getValue() & NOT_INHERITED) != 0 || member.startsWith("<") || info.added().contains(member)) continue;
			for (int i = 1; i < hierarchy.chain().size(); i++) {
				Hierarchy.Type above = hierarchy.chain().get(i);
				Integer access = above.info().methodAccess(member);
				if (access == null || (access & NOT_INHERITED) != 0 || (access & Opcodes.ACC_FINAL) == 0) continue;
				if (!overrides(hierarchy.chain(), 0, i, member)) continue;
				out.add(new LinkProblem(LinkProblem.Kind.OVERRIDES_FINAL, name + "." + member, above.name(), member));
				break;
			}
		}
	}

	/**
	 * The abstract methods nothing implements in a concrete class, by the selection rules of 5.4.6. Says nothing where a
	 * supertype is missing, as that one might implement them, nor of an interface that only a mixin gives a superclass.
	 *
	 * @param in where to report them
	 */
	static void unimplemented(MemberResolver resolver, String in, Hierarchy hierarchy, Set<LinkProblem> out) {
		if (hierarchy.missing() != null || hierarchy.isCut()) return;
		List<Hierarchy.Type> chain = hierarchy.chain();
		Set<String> seen = new HashSet<>();
		for (int i = 1; i < chain.size(); i++) {
			for (Map.Entry<String, Integer> method : chain.get(i).info().methods().entrySet()) {
				if (!isAbstract(method.getValue()) || !seen.add(method.getKey())) continue;
				if (!implemented(chain, i, method.getKey())) out.add(abstractMethod(in, chain.get(i).name(), method.getKey()));
			}
		}
		Hierarchy wide = null;
		for (ClassInfo each : hierarchy.interfaces().values()) {
			for (Map.Entry<String, Integer> method : each.methods().entrySet()) {
				String member = method.getKey();
				if (!isAbstract(method.getValue()) || !seen.add(member) || inChain(chain, member)) continue;
				List<Hierarchy.Type> specific = hierarchy.maximallySpecific(member);
				if (!areAbstract(specific, member)) continue;
				// An interface that a mixin gives may have its code.
				if (wide == null) wide = resolver.widened(hierarchy);
				if (!wide.isCut() && areAbstract(wide.maximallySpecific(member), member)) out.add(abstractMethod(in, specific.get(0).name(), member));
			}
		}
	}

	private static boolean areAbstract(List<Hierarchy.Type> types, String member) {
		return types.stream().allMatch(type -> isAbstract(type.info().methodAccess(member)));
	}

	private static LinkProblem abstractMethod(String in, String owner, String member) {
		return new LinkProblem(LinkProblem.Kind.ABSTRACT_METHOD, in, owner, member);
	}

	private static boolean isAbstract(int access) {
		return (access & Opcodes.ACC_ABSTRACT) != 0 && (access & NOT_INHERITED) == 0;
	}

	/** Whether a class declares an instance method that is selected before any interface's. */
	private static boolean inChain(List<Hierarchy.Type> chain, String member) {
		for (Hierarchy.Type type : chain) {
			Integer access = type.info().methodAccess(member);
			if (access != null && (access & NOT_INHERITED) == 0) return true;
		}
		return false;
	}

	/** Whether the nearest override below {@code chain[above]} of its abstract method has code. */
	private static boolean implemented(List<Hierarchy.Type> chain, int above, String member) {
		for (int i = 0; i < above; i++) {
			Integer access = chain.get(i).info().methodAccess(member);
			if (access == null || (access & NOT_INHERITED) != 0 || !overrides(chain, i, above, member)) continue;
			return (access & Opcodes.ACC_ABSTRACT) == 0;
		}
		return false;
	}

	/** 5.4.5: a package-private method is overridden only from its package, directly or through a method in between. */
	private static boolean overrides(List<Hierarchy.Type> chain, int below, int above, String member) {
		Hierarchy.Type overridden = chain.get(above);
		if ((overridden.info().methodAccess(member) & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0) return true;
		for (int i = below; i < above; i++) {
			Integer access = chain.get(i).info().methodAccess(member);
			if (access != null && (access & NOT_INHERITED) == 0 && MemberResolver.samePackage(chain.get(i).name(), overridden.name())) {
				return true;
			}
		}
		return false;
	}
}
