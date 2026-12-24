package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.CanonicalCode;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.patches.HookRules;

/**
 * Fails the build where a constructor of the game's leaves a field of the platform's unset. Fabric mods call the game's
 * constructors, also the ones the platform removed or changed; where such a one stays the game's, every field the platform
 * added to its class, gives a value in its own constructors and reads must get one here too. An {@code unfilled} rule of
 * the hooks says why one may stay unset, and a field that is given by hand is our own code's.
 *
 * <p>Arguments: the rules of the hooks, the Minecraft version, the list of what is given by hand, the folders with the
 * recipes of the members and of the hooks, the platform's jars and folders of generated classes separated by commas, the
 * game's patched jar, the client's jar, then the server's.
 */
public final class UnfilledFields {
	/**
	 * @param constructor the game's, as {@code class#<init>(args)V}
	 * @param field       the platform's, as {@code name:descriptor}
	 * @param values      what the platform's constructors give it
	 */
	record Gap(String constructor, String field, Set<String> values) {
		String key() {
			return constructor + " " + field;
		}
	}

	private static final Pattern ANONYMOUS = Pattern.compile("\\$\\d+$");

	private final GamePatches patches;
	private final Function<String, ClassNode> platform;
	/** The reads of the platform's own code, as {@code owner name:descriptor}. */
	private final Set<String> platformReads = new HashSet<>();

	/**
	 * @param files    the recipe files by their paths in the runtime library
	 * @param platform a class of the patched game or of the platform's, or null
	 * @param code     the platform's own classes, whose reads count
	 */
	UnfilledFields(Map<String, byte[]> files, Function<String, ClassNode> platform, Iterable<ClassNode> code) {
		patches = new GamePatches(files.keySet(), files::get, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		this.platform = platform;
		code.forEach(type -> reads(type, platformReads));
	}

	public static void main(String[] args) throws IOException {
		HookRules rules = HookRules.parse(Files.readString(Path.of(args[0])), args[1]);
		Set<String> byHand = Files.readAllLines(Path.of(args[2])).stream().map(String::strip)
				.filter(line -> !line.isEmpty() && !line.startsWith("//")).collect(Collectors.toSet());
		Map<String, byte[]> files = new TreeMap<>();
		MovedCalls.read(Path.of(args[3]), ClassRecipes.MEMBERS, files);
		MovedCalls.read(Path.of(args[4]), ClassRecipes.HOOKS, files);
		PlatformCode code = PlatformCode.read(args[5], Path.of(args[6]));
		UnfilledFields unfilled = new UnfilledFields(files, code.lookup(), code.own());

		Map<String, Gap> gaps = new TreeMap<>();
		for (int jar = 7; jar < 9; jar++) {
			for (Gap gap : unfilled.find(PlatformCode.game(Path.of(args[jar])))) gaps.putIfAbsent(gap.key(), gap);
		}
		check(gaps.values(), rules.unfilled(), byHand);
	}

	/**
	 * @throws IllegalStateException naming the gaps that nothing settles, or the rules that settle none
	 */
	static void check(Iterable<Gap> gaps, Set<String> allowed, Set<String> byHand) {
		List<String> open = new ArrayList<>();
		Set<String> unused = new TreeSet<>(allowed);
		int settled = 0;
		for (Gap gap : gaps) {
			boolean isRuled = unused.remove(gap.key());
			boolean isByHand = byHand.contains(gap.constructor().substring(0, gap.constructor().indexOf('#') + 1) + gap.field());
			if (isRuled || isByHand) settled++;
			else open.add(gap.constructor() + " leaves " + gap.field() + " unset; the platform's give it " + String.join(" or ", gap.values()));
		}
		if (!open.isEmpty()) {
			throw new IllegalStateException("Fields that a constructor of the game's leaves unset. Give each by hand, or say in a line "
					+ "\"unfilled <constructor> <field>\" of the hooks' rules why it may stay unset:\n  " + String.join("\n  ", open));
		}
		if (!unused.isEmpty()) throw new IllegalStateException("Rules of the hooks that find nothing: unfilled " + unused);
		System.out.println("Unfilled: " + settled + " settled");
	}

	/**
	 * @param game one side's classes before any change, by name
	 */
	List<Gap> find(Map<String, byte[]> game) throws IOException {
		Map<String, ClassNode> after = new TreeMap<>();
		Set<String> reads = new HashSet<>(platformReads);
		for (Map.Entry<String, byte[]> entry : game.entrySet()) {
			byte[] patched = patches.patch(entry.getKey(), entry.getValue(), method -> true).bytes();
			if (patched == entry.getValue()) continue;
			ClassNode node = MovedCalls.node(patched);
			after.put(entry.getKey(), node);
			reads(node, reads);
		}
		Function<String, ClassNode> lookup = name -> after.containsKey(name) ? after.get(name) : platform.apply(name);
		Set<String> declared = new HashSet<>();
		for (String read : reads) declared.add(declaring(read, lookup));

		List<Gap> gaps = new ArrayList<>();
		for (ClassNode type : after.values()) {
			ClassNode theirs = platform.apply(type.name);
			ClassNode vanilla = MovedCalls.node(game.get(type.name));
			if (theirs == null) continue;
			Set<String> had = vanilla.fields.stream().map(field -> field.name + ":" + field.desc).collect(Collectors.toSet());
			Set<String> hooked = patches.hooks(type.name);
			for (FieldNode field : type.fields) {
				String member = field.name + ":" + field.desc;
				if ((field.access & Opcodes.ACC_STATIC) != 0 || had.contains(member) || !declared.contains(type.name + " " + member)) continue;
				Set<String> values = values(theirs, field);
				if (values.isEmpty()) continue;
				for (MethodNode constructor : vanilla.methods) {
					String key = constructor.name + constructor.desc;
					if (!constructor.name.equals("<init>") || hooked.contains(key) || !isCalled(type, key, lookup, game)) continue;
					MethodNode platforms = method(theirs, key);
					// The platform's own form of it says whether it matters.
					if (platforms != null && (CanonicalCode.of(vanilla, constructor).equals(CanonicalCode.of(theirs, platforms))
							|| !stores(theirs, platforms, field))) {
						continue;
					}
					if (!stores(type, method(type, key), field)) gaps.add(new Gap(type.name + "#" + key, member, values));
				}
			}
		}
		return gaps;
	}

	/**
	 * Whether a constructor the game had can still be called. Mods name the classes that have names; an anonymous one is made
	 * by the class it stands in alone.
	 */
	private static boolean isCalled(ClassNode type, String constructor, Function<String, ClassNode> lookup, Map<String, byte[]> game) {
		if (!ANONYMOUS.matcher(type.name).find()) return true;
		String outer = type.name.substring(0, type.name.lastIndexOf('$'));
		ClassNode maker = game.containsKey(outer) ? lookup.apply(outer) : null;
		return maker == null || maker.methods.stream().flatMap(method -> StreamSupport.stream(method.instructions.spliterator(), false))
				.anyMatch(insn -> insn instanceof MethodInsnNode call && call.owner.equals(type.name)
						&& constructor.equals(call.name + call.desc));
	}

	private static void reads(ClassNode type, Set<String> reads) {
		for (MethodNode method : type.methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD) {
					reads.add(field.owner + " " + field.name + ":" + field.desc);
				}
			}
		}
	}

	/** The read with the class that declares the field in the place of the one it names. */
	private static String declaring(String read, Function<String, ClassNode> lookup) {
		int space = read.indexOf(' ');
		String member = read.substring(space + 1);
		for (ClassNode type = lookup.apply(read.substring(0, space)); type != null;
				type = type.superName == null ? null : lookup.apply(type.superName)) {
			if (type.fields.stream().anyMatch(field -> member.equals(field.name + ":" + field.desc))) return type.name + " " + member;
		}
		return read;
	}

	private static MethodNode method(ClassNode type, String key) {
		return type.methods.stream().filter(method -> key.equals(method.name + method.desc)).findFirst().orElse(null);
	}

	/** Whether the constructor sets the field, itself or in one it hands over to. */
	private static boolean stores(ClassNode owner, MethodNode constructor, FieldNode field) {
		Set<MethodNode> seen = new HashSet<>();
		for (MethodNode next = constructor; next != null && seen.add(next);) {
			String other = null;
			for (AbstractInsnNode insn : next.instructions) {
				if (puts(owner, insn, field)) return true;
				if (other == null && insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL && call.name.equals("<init>")
						&& call.owner.equals(owner.name) && !isNew(next, call)) {
					other = call.name + call.desc;
				}
			}
			next = other == null ? null : method(owner, other);
		}
		return false;
	}

	/** Whether a call of a constructor of the method's own class makes a new object, and hands this one over to none. */
	private static boolean isNew(MethodNode method, MethodInsnNode call) {
		int made = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW && type.desc.equals(call.owner)) made++;
			else if (insn instanceof MethodInsnNode other && other.getOpcode() == Opcodes.INVOKESPECIAL && other.name.equals("<init>")
					&& other.owner.equals(call.owner)) {
				if (other == call) return made > 0;
				made--;
			}
		}
		return false;
	}

	private static boolean puts(ClassNode owner, AbstractInsnNode insn, FieldNode field) {
		return insn instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTFIELD && put.owner.equals(owner.name)
				&& put.name.equals(field.name) && put.desc.equals(field.desc);
	}

	/** What the platform's constructors give the field, other than what it has without them. */
	private static Set<String> values(ClassNode platform, FieldNode field) {
		Set<String> values = new TreeSet<>();
		for (MethodNode method : platform.methods) {
			if (!method.name.equals("<init>")) continue;
			for (AbstractInsnNode insn : method.instructions) {
				if (!puts(platform, insn, field)) continue;
				AbstractInsnNode value = insn.getPrevious();
				while (value != null && value.getOpcode() < 0) value = value.getPrevious();
				String described = describe(method, value);
				if (described != null) values.add(described);
			}
		}
		return values;
	}

	/** The last instruction of a value in words; null for the default. */
	private static String describe(MethodNode constructor, AbstractInsnNode value) {
		int opcode = value.getOpcode();
		if (opcode == Opcodes.ACONST_NULL || opcode == Opcodes.ICONST_0 || opcode == Opcodes.LCONST_0 || opcode == Opcodes.FCONST_0
				|| opcode == Opcodes.DCONST_0) {
			return null;
		}
		if (value instanceof VarInsnNode load) return "local " + load.var + " of " + constructor.name + constructor.desc;
		if (value instanceof MethodInsnNode call) {
			return call.name.equals("<init>") ? "a new " + call.owner : "what " + call.owner + "." + call.name + call.desc + " returns";
		}
		if (value instanceof FieldInsnNode get) return get.owner + "." + get.name;
		if (value instanceof LdcInsnNode constant) return "the constant " + constant.cst;
		if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.DCONST_1) return "a constant other than zero";
		return "a computed value (opcode " + opcode + ")";
	}
}
