package io.github.cmdralph.fabricatedfml.tools.names;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The three files of names, all by the names of the obfuscated game. A method's key is its name and descriptor, a field's its
 * name in {@link #srg} and its name, a colon and its descriptor in {@link #intermediary}.
 *
 * @param mojang       Mojang's class names. Nothing else of Mojang's file is read, as the table may not hold more of it
 * @param srg          MCPConfig's names of members, by class
 * @param intermediary Fabric's names of members, by class
 * @param classes      Fabric's names of classes
 */
record Mappings(Map<String, String> mojang, Map<String, Map<String, String>> srg, Map<String, Map<String, String>> intermediary,
		Map<String, String> classes) {
	private static final String TINY = "mappings/mappings.tiny";

	static Mappings read(Path mojang, Path tsrg, Path intermediaryJar) throws IOException {
		Mappings mappings = new Mappings(new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>());
		mappings.readMojang(mojang);
		mappings.readSrg(tsrg);
		mappings.readIntermediary(intermediaryJar);
		return mappings;
	}

	private static TableException bad(Path file, int index, String what) {
		return new TableException(file + ", line " + (index + 1) + ": " + what);
	}

	/** ProGuard's format: {@code a.b.Name -> x:} for a class. Its members follow, indented, and are passed over. */
	private void readMojang(Path file) throws IOException {
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		for (int i = 0; i < lines.size(); i++) {
			String line = lines.get(i);
			if (line.isBlank() || line.startsWith("#") || Character.isWhitespace(line.charAt(0))) continue;
			int arrow = line.indexOf(" -> ");
			if (arrow < 0 || !line.endsWith(":")) throw bad(file, i, "no class of a Mojang mappings file");
			mojang.put(line.substring(arrow + 4, line.length() - 1).replace('.', '/'), line.substring(0, arrow).replace('.', '/'));
		}
		if (mojang.isEmpty()) throw new TableException("No class names in " + file);
	}

	/** TSRG2: members follow their class after one tab, and what is said of a member after two. */
	private void readSrg(Path file) throws IOException {
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		if (lines.isEmpty() || !(lines.get(0) + " ").startsWith("tsrg2 obf srg ")) throw new TableException("No tsrg2 file from obf to srg names: " + file);
		int ids = lines.get(0).endsWith(" id") ? 1 : 0;
		Map<String, String> members = null;
		for (int i = 1; i < lines.size(); i++) {
			String line = lines.get(i);
			if (line.isEmpty() || line.startsWith("\t\t")) continue;
			String[] words = line.strip().split(" ");
			if (line.charAt(0) != '\t') {
				members = srg.computeIfAbsent(words[0], name -> new HashMap<>());
				continue;
			}
			boolean isMethod = words.length > 1 && words[1].startsWith("(");
			if (members == null || words.length != (isMethod ? 3 : 2) + ids) throw bad(file, i, "no member of a class");
			if (isMethod) members.put(words[0] + words[1], words[2]);
			else members.put(words[0], words[1]);
		}
		if (srg.isEmpty()) throw new TableException("No classes in " + file);
	}

	private void readIntermediary(Path jar) throws IOException {
		List<String> lines;
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			ZipEntry entry = zip.getEntry(TINY);
			if (entry == null) throw new TableException("No " + TINY + " in " + jar);
			lines = new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		}
		if (lines.isEmpty() || !lines.get(0).equals("v1\tofficial\tintermediary")) {
			throw new TableException("No tiny v1 table from official to intermediary names: " + jar);
		}
		for (int i = 1; i < lines.size(); i++) {
			String[] words = lines.get(i).split("\t");
			if (words[0].isEmpty() || words[0].startsWith("#")) continue;
			if (words[0].equals("CLASS") && words.length == 3) {
				classes.put(words[1], words[2]);
			} else if ((words[0].equals("METHOD") || words[0].equals("FIELD")) && words.length == 5) {
				String separator = words[0].equals("FIELD") ? ":" : "";
				intermediary.computeIfAbsent(words[1], name -> new HashMap<>()).put(words[3] + separator + words[2], words[4]);
			} else {
				throw bad(jar, i, "no line of a tiny v1 table");
			}
		}
		if (classes.isEmpty()) throw new TableException("No classes in the table of " + jar);
	}
}
