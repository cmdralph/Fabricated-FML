package io.github.cmdralph.fabricatedfml.core.bytecode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;

/**
 * Lazily parsed, cached view of class structure (names, hierarchy, members and access flags) read
 * from a {@link ClassBytesSource}. Thread-safe; used by the mixin and link checks and the
 * access transformer conversion.
 */
public final class ClassIndex {
	/** Begins an addition that only takes the place of a method of the class: what {@code @Overwrite} does. */
	public static final String REPLACED = "=";

	private static final ClassInfo MISSING = new ClassInfo(0, null, List.of(), Map.of(), Map.of(), null, List.of(), null, Set.of(), false);

	/**
	 * Structural information about one class.
	 *
	 * @param nestHost            the {@code NestHost} attribute, or {@code null}
	 * @param nestMembers         the {@code NestMembers} attribute, empty if there is none
	 * @param permittedSubclasses the {@code PermittedSubclasses} attribute, or {@code null} if the class is not sealed
	 * @param added               what only mixins add: members, whose flags are unknown, as {@code name:desc} and
	 *                            {@code name(args)ret}, and interfaces by name
	 * @param isPartial           whether it is too large to look into, so that nothing is known of its own members and nest
	 */
	public record ClassInfo(int access, String superName, List<String> interfaces,
			Map<String, Integer> methods, Map<String, Integer> fields, String nestHost, List<String> nestMembers,
			List<String> permittedSubclasses, Set<String> added, boolean isPartial) {
		/** @param nameAndDesc e.g. {@code tick()V} */
		public Integer methodAccess(String nameAndDesc) {
			return methods.get(nameAndDesc);
		}

		/** @param nameAndDesc e.g. {@code level:Lnet/minecraft/world/level/Level;} */
		public Integer fieldAccess(String nameAndDesc) {
			return fields.get(nameAndDesc);
		}

		/** The interfaces the class has without mixins. */
		public List<String> ownInterfaces() {
			return added.isEmpty() ? interfaces : interfaces.stream().filter(name -> !added.contains(name)).toList();
		}

		/** The superclass, if any, and then these interfaces. */
		public List<String> ownSupertypes() {
			return superName == null ? ownInterfaces() : Stream.concat(Stream.of(superName), ownInterfaces().stream()).toList();
		}
	}

	/**
	 * What only mixins give some types.
	 *
	 * @param interfaces those that are there, nearest first
	 * @param isMissing  whether one isn't there
	 * @param isCut      whether there is more than was followed
	 */
	public record Given(Map<String, ClassInfo> interfaces, boolean isMissing, boolean isCut) {
	}

	private final ClassBytesSource source;
	private final Map<String, List<String>> additions;
	private final ClassTweaks tweaks;
	private final Map<String, ClassInfo> cache = new ConcurrentHashMap<>();
	private final ClassIndex shared;
	private final Consumer<String> reads;

	/** How many supertypes of a class are asked for, there or not; real ones have a few dozen. */
	private static final int MAX_SUPERTYPES = 1024;

	/** How many interfaces that mixins give a class are looked at, and how long their names may be together. */
	private static final int MAX_GIVEN = 256;
	private static final int MAX_GIVEN_NAMES = 16 << 10;

	/** What a member takes in memory besides the letters of its name and descriptor. */
	private static final int MEMBER = 100;

	/** The modules of the running JDK, by the packages they hold. */
	private static final Map<String, Module> JDK_PACKAGES = jdkPackages();

	/**
	 * Reads JDK class files as bytes from the runtime image so hierarchies that reach {@code java.lang.Object}
	 * resolve completely, whatever the package ({@code org/w3c/dom} and {@code com/sun/net/httpserver} too) and never from
	 * the class path. No JDK class is defined or initialised by this.
	 */
	public static final ClassBytesSource JDK = name -> {
		Module module = JDK_PACKAGES.get(name.substring(0, Math.max(name.lastIndexOf('/'), 0)));
		if (module == null) return null;
		try (InputStream in = module.getResourceAsStream(name + ".class")) {
			return in == null ? null : in.readAllBytes();
		}
	};

	private static Map<String, Module> jdkPackages() {
		Map<String, Module> packages = new HashMap<>();
		for (Module module : ModuleLayer.boot().modules()) {
			if (!module.getName().startsWith("java.") && !module.getName().startsWith("jdk.")) continue;
			for (String name : module.getPackages()) packages.put(name.replace('.', '/'), module);
		}
		return Map.copyOf(packages);
	}

	/** @param source the classes to index; JDK classes are added automatically */
	public ClassIndex(ClassBytesSource source) {
		this(source, new ClassTweaks(), Map.of());
	}

	/**
	 * The classes as they will be at runtime.
	 *
	 * @param tweaks    the class tweaks Fabric Loader applies
	 * @param additions what mixins add to classes, by target class: interfaces, which take part in member resolution like
	 *                  declared ones, and members, written {@code name:desc} for fields and {@code name(args)ret} for
	 *                  methods (treated as public); one that goes in place of a method of the class, if there is such a
	 *                  one, has {@link #REPLACED} before it
	 */
	public ClassIndex(ClassBytesSource source, ClassTweaks tweaks, Map<String, List<String>> additions) {
		// As at runtime: a java.lang class that a jar brings changes nothing, while any other goes before the JDK's own.
		this(name -> name.startsWith("java/") ? JDK.read(name) : source.or(JDK).read(name), tweaks, Map.copyOf(additions), null, name -> { });
	}

	private ClassIndex(ClassBytesSource source, ClassTweaks tweaks, Map<String, List<String>> additions, ClassIndex shared, Consumer<String> reads) {
		this.source = source;
		this.tweaks = tweaks;
		this.additions = additions;
		this.shared = shared;
		this.reads = reads;
	}

	/**
	 * The same classes as one mod sees them, sharing what is already parsed.
	 *
	 * @param more  what this mod's own mixins add, on top of this index's additions
	 * @param reads is told each class that is asked for, found or not; may be called by several threads
	 */
	public ClassIndex view(Map<String, List<String>> more, Consumer<String> reads) {
		Map<String, List<String>> all = new HashMap<>();
		more.forEach((target, added) -> {
			List<String> both = new ArrayList<>(additions.getOrDefault(target, List.of()));
			both.addAll(added);
			all.put(target, both);
		});
		return new ClassIndex(source, tweaks, all, this, reads);
	}

	/** Whether an entry of the additions is an interface and not a member. */
	public static boolean isInterface(String addition) {
		return addition.indexOf('(') < 0 && addition.indexOf(':') < 0;
	}

	/** @return class info, or {@code null} if the class is not in the source */
	public ClassInfo get(String internalName) {
		Fence.check();
		reads.accept(internalName);
		if (shared != null && !additions.containsKey(internalName)) return shared.get(internalName);
		ClassInfo info = cache.computeIfAbsent(internalName, this::load);
		return info == MISSING ? null : info;
	}

	/** The superclass (if any), then the interfaces, of a class; {@code null} if the class is not in the source. */
	public List<String> supertypes(String internalName) {
		ClassInfo info = get(internalName);
		if (info == null) return null;
		List<String> types = new ArrayList<>(info.interfaces().size() + 1);
		if (info.superName() != null) types.add(info.superName());
		types.addAll(info.interfaces());
		return types;
	}

	public boolean contains(String internalName) {
		return get(internalName) != null;
	}

	/**
	 * The interfaces that these types have only by mixins, and all that those extend. Any mod can give any number of them to
	 * a class of the game, and whoever asks depends on each: to be asked for only where something isn't found without
	 * them, and not followed further than real ones go.
	 *
	 * @param known the names of the types and of the interfaces they have themselves
	 */
	public Given given(Collection<ClassInfo> types, Set<String> known) {
		Map<String, ClassInfo> interfaces = new LinkedHashMap<>();
		Set<String> seen = new HashSet<>();
		Deque<String> queue = new ArrayDeque<>();
		int length = 0;
		boolean isMissing = false;
		Iterator<ClassInfo> next = types.iterator();
		while (next.hasNext() || !queue.isEmpty()) {
			ClassInfo from;
			boolean isGiven = !next.hasNext();
			if (isGiven) {
				String name = queue.poll();
				from = get(name);
				if (from == null) {
					isMissing = true;
					continue;
				}
				interfaces.put(name, from);
			} else {
				from = next.next();
				if (from.added().isEmpty()) continue;
			}
			for (String name : from.interfaces()) {
				if (!isGiven && !from.added().contains(name) || known.contains(name) || seen.contains(name)) continue;
				length += name.length();
				if (seen.size() == MAX_GIVEN || length > MAX_GIVEN_NAMES) return new Given(interfaces, isMissing, true);
				seen.add(name);
				queue.add(name);
			}
		}
		return new Given(interfaces, isMissing, false);
	}

	/** About how many bytes the members of a class take once it is asked for; none where it isn't looked into. */
	public static long sizeOfMembers(byte[] data) {
		return data.length > ClassBytesSource.MAX_PARSED ? 0 : ClassLimits.members(data, MEMBER);
	}

	/** Full tree (with code) of a class, not cached; {@code null} if absent or unreadable. */
	public ClassNode readNode(String internalName) {
		return readNode(internalName, ClassReader.SKIP_FRAMES);
	}

	/** Full tree of a class, read with {@code parsingOptions} ({@link ClassReader#accept}), not cached; {@code null} if absent or unreadable. */
	public ClassNode readNode(String internalName, int parsingOptions) {
		reads.accept(internalName);
		return source.readNode(internalName, parsingOptions);
	}

	private ClassInfo load(String internalName) {
		byte[] data;
		try {
			data = source.read(internalName);
		} catch (IOException e) {
			return MISSING;
		}
		if (data == null || !ClassLimits.allow(data)) return MISSING;
		try {
			Collector collector = new Collector();
			ClassReader reader = new ClassReader(data);
			// The JVM loads no class from a file that holds another.
			if (!internalName.equals(reader.getClassName())) return MISSING;
			boolean isPartial = data.length > ClassBytesSource.MAX_PARSED;
			if (isPartial) collector.visit(0, reader.getAccess(), internalName, null, reader.getSuperName(), reader.getInterfaces());
			else reader.accept(collector, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			Set<String> interfaces = new LinkedHashSet<>(collector.interfaces == null ? List.of() : List.of(collector.interfaces));
			interfaces.addAll(tweaks.interfacesOf(internalName));
			collector.methods.replaceAll((method, access) -> {
				int paren = method.indexOf('(');
				return tweaks.methodAccess(internalName, method.substring(0, paren), method.substring(paren), access);
			});
			collector.fields.replaceAll((field, access) -> {
				int colon = field.indexOf(':');
				return tweaks.fieldAccess(internalName, field.substring(0, colon), field.substring(colon + 1), access);
			});
			Set<String> added = new HashSet<>();
			for (String extra : additions.getOrDefault(internalName, List.of())) {
				if (isInterface(extra)) {
					if (interfaces.add(extra)) added.add(extra);
				} else if (extra.indexOf('(') < 0) {
					if (collector.fields.putIfAbsent(extra, Opcodes.ACC_PUBLIC) == null) added.add(extra);
				} else {
					String method = extra.startsWith(REPLACED) ? extra.substring(REPLACED.length()) : extra;
					// A mixin's method takes the place of one that is there, final or not.
					boolean isThere = collector.methods.computeIfPresent(method, (name, access) -> access & ~Opcodes.ACC_FINAL) != null;
					if (isThere || extra.startsWith(REPLACED)) continue;
					collector.methods.put(method, Opcodes.ACC_PUBLIC);
					added.add(method);
				}
			}
			// An extendable class also stops being sealed; ClassTweaks says which are by what it makes of a final flag.
			boolean extendable = (tweaks.classAccess(internalName, Opcodes.ACC_FINAL) & Opcodes.ACC_FINAL) == 0;
			List<String> permitted = extendable || collector.permitted == null ? null : List.copyOf(collector.permitted);
			return new ClassInfo(tweaks.classAccess(internalName, collector.access), collector.superName, List.copyOf(interfaces),
					Collections.unmodifiableMap(collector.methods), Collections.unmodifiableMap(collector.fields),
					collector.nestHost, List.copyOf(collector.nestMembers), permitted, Set.copyOf(added), isPartial);
		} catch (RuntimeException | StackOverflowError e) {
			// Corrupt class files are treated as absent (ClassBytesSource.readNode); callers report the consequence.
			return MISSING;
		}
	}

	/** Result of resolving a member through the class hierarchy. */
	public enum Resolution {
		/** Found on the class or a supertype within the index. */
		FOUND,
		/** Definitely absent: the full hierarchy is inside the index and has no such member. */
		MISSING,
		/** Hierarchy leaves the index (e.g. reaches JDK classes); cannot decide. */
		UNKNOWN
	}

	/** Resolves a method ({@code name + desc}) in {@code owner} or any supertype. */
	public Resolution resolveMethod(String owner, String nameAndDesc) {
		return resolve(owner, info -> info.methods().containsKey(nameAndDesc));
	}

	/** Resolves a field ({@code name:desc}) in {@code owner} or any supertype. */
	public Resolution resolveField(String owner, String nameAndDesc) {
		return resolve(owner, info -> info.fields().containsKey(nameAndDesc));
	}

	private Resolution resolve(String owner, Predicate<ClassInfo> has) {
		Deque<String> queue = new ArrayDeque<>();
		Set<String> seen = new HashSet<>(List.of(owner));
		List<ClassInfo> found = new ArrayList<>();
		queue.add(owner);
		boolean leftIndex = false;
		while (!queue.isEmpty()) {
			ClassInfo info = get(queue.poll());
			if (info == null) {
				leftIndex = true;
				continue;
			}
			if (has.test(info)) return Resolution.FOUND;
			leftIndex |= info.isPartial();
			found.add(info);
			for (String name : info.ownSupertypes()) {
				if (seen.size() > MAX_SUPERTYPES) return Resolution.UNKNOWN;
				if (seen.add(name)) queue.add(name);
			}
		}
		Given given = given(found, seen);
		if (given.interfaces().values().stream().anyMatch(has)) return Resolution.FOUND;
		return leftIndex || given.isMissing() || given.isCut() || given.interfaces().values().stream().anyMatch(ClassInfo::isPartial)
				? Resolution.UNKNOWN : Resolution.MISSING;
	}

	private static final class Collector extends ClassVisitor {
		int access;
		String superName;
		String[] interfaces;
		String nestHost;
		final List<String> nestMembers = new ArrayList<>();
		List<String> permitted;
		final Map<String, Integer> methods = new LinkedHashMap<>();
		final Map<String, Integer> fields = new LinkedHashMap<>();

		Collector() {
			super(Opcodes.ASM9);
		}

		@Override
		public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
			this.access = access;
			this.superName = superName;
			this.interfaces = interfaces;
		}

		@Override
		public void visitNestHost(String nestHost) {
			this.nestHost = nestHost;
		}

		@Override
		public void visitNestMember(String nestMember) {
			nestMembers.add(nestMember);
		}

		@Override
		public void visitPermittedSubclass(String permittedSubclass) {
			if (permitted == null) permitted = new ArrayList<>();
			permitted.add(permittedSubclass);
		}

		@Override
		public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
			methods.put(name + descriptor, access);
			return null;
		}

		@Override
		public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
			fields.put(name + ":" + descriptor, access);
			return null;
		}
	}
}
