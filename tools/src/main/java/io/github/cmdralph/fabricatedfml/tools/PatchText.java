package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.Type;

/**
 * What a source patch writes entirely itself: the declarations whose every line it adds. A diff may put a block of added
 * lines one or more lines up or down when the lines at its edge repeat, so every such position counts.
 */
final class PatchText {
	private static final Pattern ANNOTATION = Pattern.compile("@(?!interface\\b)[\\w.$]+(\\s*\\((?:[^()]|\\([^()]*\\))*\\))?");
	private static final Pattern NOT_A_DECLARATION = Pattern.compile(".*(?:[=(.?:!&|+-]|\\b(?:return|new|throw|else|case|yield))\\s*$|.*=.*",
			Pattern.DOTALL);
	/** A constructor's declaration has no type before the name: modifiers and type parameters at most. */
	private static final Pattern CONSTRUCTOR_HEADER = Pattern.compile("(?:(?:public|protected|private)\\s*)?(?:<[^()]*>)?");
	private static final Pattern TYPE_VARIABLE = Pattern.compile("[A-Z][0-9]?");

	/** The blocks of added lines, without comments and the insides of literals. */
	private final List<String> blocks;

	private final SourceNames names;

	private PatchText(List<String> blocks, SourceNames names) {
		this.blocks = blocks;
		this.names = names;
	}

	static PatchText parse(String diff) {
		return parse(diff, SourceNames.SAME);
	}

	/** @param names what the patch calls what is asked about, which is always by the names the game runs with */
	static PatchText parse(String diff, SourceNames names) {
		List<String> blocks = new ArrayList<>();
		List<String> lines = new ArrayList<>();
		List<Boolean> added = new ArrayList<>();
		boolean inHunk = false;
		for (String line : diff.split("\\R")) {
			if (line.startsWith("@@")) {
				hunk(lines, added, blocks);
				inHunk = true;
			} else if (inHunk && !line.startsWith("-") && !line.startsWith("\\")) {
				lines.add(line.isEmpty() ? "" : line.substring(1));
				added.add(line.startsWith("+"));
			}
		}
		hunk(lines, added, blocks);
		return new PatchText(blocks, names);
	}

	/** Reads one hunk's lines as they are after the patch, and clears them. */
	private static void hunk(List<String> lines, List<Boolean> added, List<String> blocks) {
		int end = 0;
		for (int start = 0; start < lines.size(); start = end + 1) {
			end = start;
			while (end < lines.size() && added.get(end)) end++;
			if (end == start) continue;
			block(lines, start, end, blocks);
			// A diff may take the closing brace of added code for the one vanilla had, and add that one further up instead.
			if (end < lines.size() && lines.get(end).strip().equals("}") && lines.subList(start, end).contains(lines.get(end))) {
				block(lines, start, end + 1, blocks);
			}
			for (int up = 1; start - up >= 0 && !added.get(start - up) && lines.get(start - up).equals(lines.get(end - up)); up++) {
				block(lines, start - up, end - up, blocks);
			}
			for (int down = 1; end + down <= lines.size() && !added.get(end + down - 1)
					&& lines.get(end + down - 1).equals(lines.get(start + down - 1)); down++) {
				block(lines, start + down, end + down, blocks);
			}
		}
		lines.clear();
		added.clear();
	}

	private static void block(List<String> lines, int start, int end, List<String> blocks) {
		blocks.add(code(String.join("\n", lines.subList(start, end))));
	}

	/** The source with comments blanked and literals emptied, so that brackets in them don't count. */
	private static String code(String source) {
		StringBuilder out = new StringBuilder(source.length());
		boolean comment = false;
		for (String line : source.split("\n", -1)) {
			// The middle of a comment that opened above the block.
			if (!comment && (line.strip().startsWith("* ") || line.strip().equals("*") || line.strip().equals("*/"))) line = "";
			for (int i = 0; i < line.length(); i++) {
				char c = line.charAt(i);
				if (comment) {
					if (line.startsWith("*/", i)) {
						comment = false;
						i++;
					}
				} else if (line.startsWith("//", i)) {
					break;
				} else if (line.startsWith("/*", i)) {
					comment = true;
					i++;
				} else if (c == '"' || c == '\'') {
					out.append(c);
					for (i++; i < line.length() && line.charAt(i) != c; i++) {
						if (line.charAt(i) == '\\') i++;
					}
					out.append(c);
				} else {
					out.append(c);
				}
			}
			out.append('\n');
		}
		return out.toString();
	}

	/** Whether the patch writes this method, its declaration and all its body. */
	boolean writesMethod(String name, String desc) {
		Type[] parameters = Type.getArgumentTypes(desc);
		return names.method(name).stream().anyMatch(source -> written(source, parameters, PatchText::methodHeader) != null);
	}

	/**
	 * The source of the constructor as the patch writes it, declaration and all its body; null when it doesn't.
	 *
	 * @param type       the class, by internal or simple name
	 * @param parameters the parameters the source declares, without those the compiler adds
	 */
	String constructor(String type, Type[] parameters) {
		return written(Constructors.simpleName(names.type(type)), parameters, header -> CONSTRUCTOR_HEADER.matcher(header).matches());
	}

	private String written(String name, Type[] parameters, Predicate<String> declaring) {
		Pattern pattern = Pattern.compile("(?<![\\w.$])" + Pattern.quote(name) + "\\s*\\(");
		for (String block : blocks) {
			Matcher matcher = pattern.matcher(block);
			while (matcher.find()) {
				if (!declaring.test(header(block, matcher.start()))) continue;
				int close = matching(block, matcher.end() - 1, '(', ')');
				if (close < 0 || !same(block.substring(matcher.end(), close), sources(parameters))) continue;
				int next = close + 1;
				while (next < block.length() && block.charAt(next) != '{' && block.charAt(next) != ';' && block.charAt(next) != '}') next++;
				if (next >= block.length() || block.charAt(next) == '}') continue;
				int end = block.charAt(next) == ';' ? next : matching(block, next, '{', '}');
				if (end >= 0) return block.substring(matcher.start(), end + 1);
			}
		}
		return null;
	}

	private Type[] sources(Type[] parameters) {
		return Arrays.stream(parameters).map(names::source).toArray(Type[]::new);
	}

	/** Whether the patch writes this field's declaration. */
	boolean writesField(String name) {
		return declares(name, "=;,");
	}

	/** Whether the patch writes this field's declaration, and a value in it. */
	boolean declaresValue(String name) {
		return declares(name, "=");
	}

	private boolean declares(String name, String followedBy) {
		return names.field(name).stream().anyMatch(source -> declaresAs(source, followedBy));
	}

	private boolean declaresAs(String name, String followedBy) {
		Pattern pattern = Pattern.compile("(?<![\\w.$])" + Pattern.quote(name) + "(?![\\w$])\\s*(?:\\[\\s*]\\s*)?([" + followedBy + "])");
		for (String block : blocks) {
			Matcher matcher = pattern.matcher(block);
			while (matcher.find()) {
				if (methodHeader(header(block, matcher.start())) && statementEnds(block, matcher.start(1))) return true;
			}
		}
		return false;
	}

	/** Whether the patch writes this class, from its declaration to its closing brace. */
	boolean writesClass(String simpleName) {
		Pattern pattern = Pattern.compile("\\b(?:class|interface|record|enum)\\s+" + Pattern.quote(simpleName) + "(?![\\w$])");
		for (String block : blocks) {
			Matcher matcher = pattern.matcher(block);
			while (matcher.find()) {
				int brace = block.indexOf('{', matcher.end());
				if (brace >= 0 && matching(block, brace, '{', '}') >= 0) return true;
			}
		}
		return false;
	}

	/** Whether an added line gives this name a value. */
	boolean assigns(String name) {
		return names.field(name).stream().anyMatch(source -> {
			Pattern pattern = Pattern.compile("(?<![\\w$])" + Pattern.quote(source) + "\\s*=(?!=)");
			return blocks.stream().anyMatch(block -> pattern.matcher(block).find());
		});
	}

	/** What the patch may call a field. */
	Set<String> fieldNames(String name) {
		return names.field(name);
	}

	/** What stands before a name, back to the last statement or brace, without annotations. */
	private static String header(String block, int name) {
		int start = name;
		while (start > 0 && ";{}".indexOf(block.charAt(start - 1)) < 0) start--;
		return ANNOTATION.matcher(block.substring(start, name)).replaceAll(" ").strip();
	}

	/** Whether what stands before a name reads as the start of a method's or field's declaration: a type, at least. */
	private static boolean methodHeader(String header) {
		return !header.isEmpty() && !NOT_A_DECLARATION.matcher(header).matches();
	}

	private static boolean statementEnds(String block, int from) {
		int depth = 0;
		for (int i = from; i < block.length(); i++) {
			char c = block.charAt(i);
			if (c == '(' || c == '{' || c == '[') depth++;
			else if (c == ')' || c == '}' || c == ']') depth--;
			else if (c == ';' && depth == 0) return true;
		}
		return false;
	}

	private static int matching(String text, int open, char left, char right) {
		int depth = 0;
		for (int i = open; i < text.length(); i++) {
			if (text.charAt(i) == left) depth++;
			else if (text.charAt(i) == right && --depth == 0) return i;
		}
		return -1;
	}

	/** Whether a source parameter list names the types of a descriptor. */
	private static boolean same(String source, Type[] parameters) {
		List<String> written = new ArrayList<>();
		int depth = 0;
		int start = 0;
		String text = ANNOTATION.matcher(source).replaceAll(" ");
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '<') depth++;
			else if (c == '>') depth--;
			else if (c == ',' && depth == 0) {
				written.add(text.substring(start, i));
				start = i + 1;
			}
		}
		if (!text.substring(start).isBlank()) written.add(text.substring(start));
		if (written.size() != parameters.length) return false;
		for (int i = 0; i < parameters.length; i++) {
			if (!same(written.get(i), parameters[i])) return false;
		}
		return true;
	}

	private static boolean same(String parameter, Type type) {
		String declared = parameter.strip().replaceFirst("^final\\s+", "");
		for (String previous = ""; !previous.equals(declared); ) {
			previous = declared;
			declared = declared.replaceAll("<[^<>]*>", "");
		}
		declared = declared.replace("...", "[] ").strip();
		int name = declared.length();
		while (name > 0 && Character.isJavaIdentifierPart(declared.charAt(name - 1))) name--;
		declared = declared.substring(0, name).replaceAll("\\s", "");
		String base = declared.replace("[]", "");
		base = base.substring(base.lastIndexOf('.') + 1);
		int dimensions = (declared.length() - declared.replace("[]", "").length()) / 2;
		int actual = type.getSort() == Type.ARRAY ? type.getDimensions() : 0;
		Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
		// A type variable stands for whatever its bound erases to.
		if (TYPE_VARIABLE.matcher(base).matches() && element.getSort() == Type.OBJECT) return dimensions <= actual;
		String simple = element.getClassName();
		simple = simple.substring(Math.max(simple.lastIndexOf('.'), simple.lastIndexOf('$')) + 1);
		return dimensions == actual && base.equals(simple);
	}
}
