package io.github.cmdralph.fabricatedfml.core.enums;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * What a mod's entries ask of the game and the mods, checked on bytes: what is wrong here would stop the game as the enum's
 * class loads.
 */
public final class EnumChecks {
	/**
	 * The bytes that the constants of all mods may add to the static initialiser of an enum. A method holds 65535; the
	 * largest of the game's extensible enums takes 400 itself, and other mods' mixins may put code there too.
	 */
	static final int MAX_CODE = 60_000;

	private final EnumTable table;
	private final ClassIndex world;

	/** @param world the classes as they will be at runtime, without the added constants */
	public EnumChecks(EnumTable table, ClassIndex world) {
		this.table = table;
		this.world = world;
	}

	/** An enum that is extended. */
	private record Target(EnumInfo about, ClassNode declared) {
	}

	/**
	 * @param entries those of the mods of one jar in the mods folder
	 * @param broken  is told why they can't be loaded
	 */
	public void check(List<EnumEntry> entries, Consumer<String> broken) {
		Map<String, EnumEntry> names = new HashMap<>();
		entries.stream().sorted().forEach(entry -> {
			EnumEntry first = names.putIfAbsent(entry.target() + " " + entry.name(), entry);
			if (first != null) broken.accept(duplicate(first, entry));
		});
		Map<String, List<EnumEntry>> byTarget = new LinkedHashMap<>();
		entries.forEach(entry -> byTarget.computeIfAbsent(entry.target(), target -> new ArrayList<>()).add(entry));
		byTarget.forEach((name, some) -> {
			EnumInfo about = table.enums().get(name);
			ClassNode declared = null;
			if (about == null) {
				declared = world.readNode(name, ClassReader.SKIP_FRAMES);
				// An enum of a mod that isn't there: the platform ignores what would extend it.
				if (declared == null) return;
				if ((declared.access & Opcodes.ACC_ENUM) == 0 || !declared.interfaces.contains(table.marker())) {
					broken.accept("Tried to extend non-enum class or non-extensible enum: " + name.replace('/', '.'));
					return;
				}
				about = EnumInfo.of(declared, table.api());
			}
			String lacks = lacks(name, about);
			if (lacks != null) {
				broken.accept(lacks);
				return;
			}
			Target target = new Target(about, declared);
			boolean[] isGood = {true};
			for (EnumEntry entry : some) check(entry, target, problem -> {
				isGood[0] = false;
				broken.accept(problem);
			});
			if (isGood[0] && declared != null) tryOut(name, some, target, broken);
		});
	}

	/** Why the enum takes no constant of any entry, or null. */
	private static String lacks(String name, EnumInfo about) {
		if (about.patch().lacks() != null) return "no constant can be added to " + name.replace('/', '.') + ": " + about.patch().lacks();
		if (about.indexed() >= 0 && about.indexed() == about.named()) {
			return "ID and name parameter cannot have the same index on enum " + name.replace('/', '.');
		}
		return null;
	}

	/** A mod's enum may be written in a way that can't be changed; the game's are known. */
	private void tryOut(String name, List<EnumEntry> entries, Target target, Consumer<String> broken) {
		try {
			EnumExtender.extend(target.declared(), entries, target.about(), table.api());
			EnumExtender.answer(target.declared(), table.api());
			target.declared().accept(new ClassWriter(0));
		} catch (RuntimeException e) {
			broken.accept("its enum " + name.replace('/', '.') + " can't be extended: " + e.getMessage());
		}
	}

	/** FML's message, naming the two mods in the order their entries are added in. */
	private static String duplicate(EnumEntry one, EnumEntry other) {
		if (one.mod().equals(other.mod())) return "Found duplicate field " + one.name() + " for enum " + one.target() + ", listed twice by mod " + one.mod();
		boolean isFirst = one.compareTo(other) <= 0;
		return "Found duplicate field " + one.name() + " for enum " + one.target() + ", provided by mods " + (isFirst ? one : other).mod() + " and "
				+ (isFirst ? other : one).mod();
	}

	private void check(EnumEntry entry, Target target, Consumer<String> broken) {
		String where = " for field " + entry.name() + " in enum " + entry.target() + ", specified by mod " + entry.mod();
		EnumInfo about = target.about();
		if (about.constants().contains(entry.name())) broken.accept("The enum " + entry.target() + " already has a field " + entry.name()
				+ ", which mod " + entry.mod() + " would add");
		if (about.missing().contains(entry.descriptor())) {
			broken.accept("it uses a constructor that the platform adds to " + entry.target() + " and Fabricated-FML doesn't add yet: " + entry.constructor());
		} else if (!about.constructors().contains(entry.descriptor())) {
			broken.accept("Invalid, non-existant or disallowed constructor '" + entry.constructor() + "'" + where);
		} else if (!checkTypes(entry, about, where, broken)) {
			return;
		}
		if (entry.params() instanceof EnumEntry.Values values) {
			checkValues(entry, values.values(), about, where, broken);
		} else if (entry.params() instanceof EnumEntry.FromField source) {
			checkSource(source.owner(), source.field() + ":L" + table.api() + "EnumProxy;", true, target, where, broken);
		} else if (entry.params() instanceof EnumEntry.FromMethod source) {
			checkSource(source.owner(), source.method() + "(ILjava/lang/Class;)Ljava/lang/Object;", false, target, where, broken);
		}
	}

	/** Whether the parameters that the platform fills or looks at are of the types it needs for that. */
	private static boolean checkTypes(EnumEntry entry, EnumInfo about, String where, Consumer<String> broken) {
		Type[] types = Type.getArgumentTypes(entry.constructor());
		boolean fit = true;
		int named = about.named();
		if (named >= 0 && named < types.length && !types[named].getDescriptor().equals("Ljava/lang/String;")) {
			broken.accept("Expected String at index " + named + " in parameters" + where);
			fit = false;
		}
		int indexed = about.indexed();
		if (indexed >= 0 && indexed < types.length && types[indexed].getSort() != Type.INT) {
			broken.accept("Expected int at index " + indexed + " in parameters" + where);
			fit = false;
		}
		return fit;
	}

	private static void checkValues(EnumEntry entry, List<Object> values, EnumInfo about, String where, Consumer<String> broken) {
		int indexed = about.indexed();
		if (indexed >= 0 && indexed < values.size() && !Integer.valueOf(-1).equals(values.get(indexed))) {
			broken.accept("Expected -1 as ID parameter at index " + indexed + " in parameters" + where);
		}
		int named = about.named();
		if (named < 0 || named >= values.size() || named == indexed) return;
		if (!(values.get(named) instanceof String name)) {
			broken.accept("Expected String at index " + named + " in parameters" + where);
		} else if (!name.startsWith(entry.mod() + ":")) {
			broken.accept("Name parameter must be prefixed by mod ID: '" + name + "' provided by mod '" + entry.mod() + "'");
		}
	}

	/**
	 * @param member written as {@link ClassIndex} takes it
	 * @param target the enum, whose code reaches for the member: what isn't public has to be in its package
	 */
	private void checkSource(String owner, String member, boolean isField, Target target, String where, Consumer<String> broken) {
		String source = "Parameter source " + owner.replace('/', '.') + "." + member.split("[:(]", 2)[0] + where;
		ClassIndex.ClassInfo info = world.get(owner);
		if (info == null) {
			broken.accept(source + ", isn't there: there is no such class");
			return;
		}
		ClassIndex.Resolution resolution = isField ? world.resolveField(owner, member) : world.resolveMethod(owner, member);
		if (resolution == ClassIndex.Resolution.MISSING) {
			broken.accept(source + (isField ? ", isn't there: there is no such EnumProxy field" : ", isn't there: there is no such method"));
			return;
		}
		Integer access = isField ? info.fieldAccess(member) : info.methodAccess(member);
		boolean isShared = target.declared() != null && folder(owner).equals(folder(target.declared().name));
		boolean isOpen = isShared || (info.access() & Opcodes.ACC_PUBLIC) != 0 && (access == null || (access & Opcodes.ACC_PUBLIC) != 0);
		if (access != null && (access & Opcodes.ACC_STATIC) == 0) broken.accept(source + ", isn't static");
		else if (!isOpen || access != null && (access & Opcodes.ACC_PRIVATE) != 0) broken.accept(source + ", can't be reached from the enum");
		else if (!isField && (info.access() & Opcodes.ACC_INTERFACE) != 0) broken.accept(source + ", is in an interface, where the platform can't call it");
	}

	private static String folder(String name) {
		return name.substring(0, Math.max(0, name.lastIndexOf('/')));
	}

	/**
	 * Those of the mods that can't be there together, with the reason. A constant's name starts with its mod's id, so of
	 * mods that add one name to one enum, the one with the longest id has the best claim to it and the others are left out.
	 * Where the mods add more to an enum than it can take, those that take the most of it are.
	 *
	 * @param mods the entries of each jar, in load order
	 */
	public static <K> Map<K, String> clashes(Map<K, List<EnumEntry>> mods) {
		Map<K, Map<String, Integer>> code = new HashMap<>();
		mods.forEach((mod, entries) -> {
			Map<String, Integer> own = new TreeMap<>();
			entries.forEach(entry -> own.merge(entry.target(), EnumExtender.size(entry), Integer::sum));
			code.put(mod, own);
		});
		Map<K, String> tooLarge = new LinkedHashMap<>();
		while (true) {
			Map<K, List<EnumEntry>> left = new LinkedHashMap<>(mods);
			left.keySet().removeAll(tooLarge.keySet());
			// Again each time: what goes for its size takes no name from another.
			Map<K, String> clashes = sameNames(left);
			left.keySet().removeAll(clashes.keySet());
			if (!leaveOutLargest(left.keySet(), code, tooLarge)) {
				clashes.putAll(tooLarge);
				return clashes;
			}
		}
	}

	/** Puts the jar that takes the most of an overfull enum into {@code tooLarge}; false when no enum is overfull. */
	private static <K> boolean leaveOutLargest(Set<K> mods, Map<K, Map<String, Integer>> code, Map<K, String> tooLarge) {
		Map<String, Integer> total = new TreeMap<>();
		mods.forEach(mod -> code.get(mod).forEach((target, bytes) -> total.merge(target, bytes, Integer::sum)));
		for (Map.Entry<String, Integer> target : total.entrySet()) {
			if (target.getValue() <= MAX_CODE) continue;
			K largest = null;
			int most = 0;
			for (K mod : mods) {
				int bytes = code.get(mod).getOrDefault(target.getKey(), 0);
				if (bytes < most) continue;
				largest = mod;
				most = bytes;
			}
			tooLarge.put(largest, "its constants take the most room in " + Type.getObjectType(target.getKey()).getClassName()
					+ ", to which the mods add more than an enum can take");
			return true;
		}
		return false;
	}

	/** The mod that a name goes to, with the entry that claims it. */
	private record Claim<K>(K mod, EnumEntry entry) {
	}

	/**
	 * Those that lose a name to another. One only goes for one that stays itself; where each of them loses to another,
	 * the last in load order goes, and the rest are looked at again.
	 */
	private static <K> Map<K, String> sameNames(Map<K, List<EnumEntry>> mods) {
		Map<K, String> lost = new LinkedHashMap<>();
		Map<K, List<EnumEntry>> left = new LinkedHashMap<>(mods);
		while (true) {
			Map<String, Claim<K>> owners = new HashMap<>();
			left.forEach((mod, entries) -> entries.forEach(entry -> owners.merge(entry.target() + " " + entry.name(), new Claim<>(mod, entry),
					(first, other) -> other.entry().mod().length() > first.entry().mod().length() ? other : first)));
			Map<K, List<Map.Entry<EnumEntry, Claim<K>>>> losses = new LinkedHashMap<>();
			left.forEach((mod, entries) -> entries.forEach(entry -> {
				Claim<K> owner = owners.get(entry.target() + " " + entry.name());
				if (!owner.mod().equals(mod)) losses.computeIfAbsent(mod, key -> new ArrayList<>()).add(Map.entry(entry, owner));
			}));
			if (losses.isEmpty()) return lost;
			Map<K, String> out = new LinkedHashMap<>();
			K last = null;
			for (Map.Entry<K, List<Map.Entry<EnumEntry, Claim<K>>>> loser : losses.entrySet()) {
				last = loser.getKey();
				loser.getValue().stream().filter(loss -> !losses.containsKey(loss.getValue().mod())).findFirst()
						.ifPresent(loss -> out.put(loser.getKey(), reason(loss.getKey(), loss.getValue().entry())));
			}
			if (out.isEmpty()) {
				Map.Entry<EnumEntry, Claim<K>> loss = losses.get(last).get(0);
				out.put(last, reason(loss.getKey(), loss.getValue().entry()));
			}
			lost.putAll(out);
			left.keySet().removeAll(out.keySet());
		}
	}

	private static String reason(EnumEntry lost, EnumEntry kept) {
		return duplicate(lost, kept) + "; " + kept.mod() + " keeps it, as its id fits the name best";
	}
}
