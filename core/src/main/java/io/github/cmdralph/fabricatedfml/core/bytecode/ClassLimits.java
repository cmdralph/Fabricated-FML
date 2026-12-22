package io.github.cmdralph.fabricatedfml.core.bytecode;

/**
 * Tells class files made to fill memory from others before they are parsed. A name is in the file once however often it is
 * used, so a small file can stand for gigabytes of names, and a length in it can be a lie.
 */
final class ClassLimits {
	/** The longest name or descriptor; real mods' longest is 1737. */
	private static final int MAX_NAME = 8192;
	/** The JVM loads no class with a method that takes more. */
	private static final int MAX_ARGUMENTS = 255;
	/** How long the names and descriptors of all members may be together, for each byte of the file; real ones reach 3. */
	private static final int MAX_MEMBERS = 8;
	private static final int ALWAYS = 1 << 16;
	/** The JVM's limit for one method. */
	private static final int MAX_CODE = 65_535;

	private final byte[] data;
	private final int[] constants;
	private int at = 8;
	/** The members seen, and how long their names and descriptors are. */
	private int count;
	private long together;

	private ClassLimits(byte[] data) {
		this.data = data;
		constants = new int[next2(8)];
		at = 10;
	}

	/** Whether the class can be parsed safely; also false for much of what is no class at all. */
	static boolean allow(byte[] data) {
		try {
			ClassLimits limits = new ClassLimits(data);
			return limits.names() && limits.members();
		} catch (ArrayIndexOutOfBoundsException e) {
			return false;
		}
	}

	/** How long the names and descriptors of all members are together, with {@code each} added for every one; 0 where the class can't be parsed. */
	static long members(byte[] data, int each) {
		try {
			ClassLimits limits = new ClassLimits(data);
			return limits.names() && limits.members() ? limits.together + (long) each * limits.count : 0;
		} catch (ArrayIndexOutOfBoundsException e) {
			return 0;
		}
	}

	private int next2(int offset) {
		return (data[offset] & 0xFF) << 8 | data[offset + 1] & 0xFF;
	}

	private int take2() {
		at += 2;
		return next2(at - 2);
	}

	private int take4() {
		at += 4;
		return next2(at - 4) << 16 | next2(at - 2);
	}

	private boolean names() {
		for (int i = 1; i < constants.length; i++) {
			constants[i] = at;
			switch (data[at]) {
				case 1 -> at += 3 + next2(at + 1);
				case 3, 4, 9, 10, 11, 12, 17, 18 -> at += 5;
				case 5, 6 -> {
					at += 9;
					i++;
				}
				case 7, 8, 16, 19, 20 -> at += 3;
				case 15 -> at += 4;
				default -> {
					return false;
				}
			}
		}
		for (int constant : constants) {
			if (constant == 0) continue;
			boolean fits = switch (data[constant]) {
				case 7, 16 -> fits(next2(constant + 1));
				case 12 -> fits(next2(constant + 1)) && fits(next2(constant + 3));
				default -> true;
			};
			if (!fits) return false;
		}
		return true;
	}

	private int length(int name) {
		return next2(constants[name] + 1);
	}

	private boolean fits(int name) {
		int length = length(name);
		return length <= MAX_NAME && (length <= MAX_ARGUMENTS || arguments(constants[name] + 3, length) <= MAX_ARGUMENTS);
	}

	private int arguments(int start, int length) {
		if (data[start] != '(') return 0;
		int count = 0;
		for (int i = start + 1; i < start + length && data[i] != ')'; i++) {
			if (data[i] == '[') continue;
			if (data[i] == 'L') while (i < start + length && data[i] != ';') i++;
			count++;
		}
		return count;
	}

	/** ASM makes room for as much as an attribute or a method's code says it takes, so none may claim more than there is. */
	private boolean attributes(int end, boolean ofMethod) {
		for (int left = take2(); left > 0; left--) {
			int name = take2();
			int size = take4();
			if (size < 0 || size > end - at) return false;
			int next = at + size;
			// Elsewhere the JVM and ASM take one of that name for an attribute they don't know.
			if (ofMethod && isCode(name)) {
				at += 4;
				int code = take4();
				if (code < 0 || code > MAX_CODE) return false;
				at += code;
				int handlers = take2();
				at += 8 * handlers;
				if (!attributes(next, false)) return false;
			}
			at = next;
		}
		return true;
	}

	private boolean isCode(int name) {
		int start = constants[name];
		return length(name) == 4 && data[start + 3] == 'C' && data[start + 4] == 'o' && data[start + 5] == 'd' && data[start + 6] == 'e';
	}

	private boolean members() {
		at += 6;
		int interfaces = take2();
		at += 2 * interfaces;
		for (int kind = 0; kind < 2; kind++) {
			for (int left = take2(); left > 0; left--) {
				at += 2;
				int name = take2();
				int descriptor = take2();
				if (!fits(name) || !fits(descriptor)) return false;
				count++;
				together += length(name) + length(descriptor);
				if (!attributes(data.length, kind == 1)) return false;
			}
		}
		return attributes(data.length, false) && together <= Math.max(ALWAYS, (long) MAX_MEMBERS * data.length);
	}
}
