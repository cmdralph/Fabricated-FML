package io.github.cmdralph.fabricatedfml.tools.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.Remapper;

/**
 * The names of 1.20.1. The game jars are obfuscated, Forge runs on Mojang's class names with SRG member names, and Fabric
 * on Intermediary. Only class names are taken from Mojang's file.
 *
 * <p>A member is looked up by its class and, for a method, its descriptor: an SRG name alone does not tell the
 * Intermediary name, as enum constants and other fields keep plain names in SRG ({@code RED}), and one {@code m_} name
 * can stand for methods that Intermediary tells apart.
 */
final class ForgeMappings {
	private static final String INTERMEDIARY_TABLE = "mappings/mappings.tiny";

	/** Class names by obfuscated name. */
	private final Map<String, String> forge = new HashMap<>();
	/** SRG names by obfuscated class, then {@code name(args)ret} or a field's name. */
	private final Map<String, Map<String, String>> srg = new HashMap<>();
	/** Intermediary names by Forge class, then SRG {@code name(args)ret} or a field's SRG name. */
	private final Map<String, Map<String, String>> members = new HashMap<>();
	private final Map<String, String> intermediaryByForge = new HashMap<>();
	private final Map<String, String> forgeByIntermediary = new HashMap<>();

	static ForgeMappings read(Options.Forge files) throws InputException {
		ForgeMappings mappings = new ForgeMappings();
		mappings.readClassNames(files.classNames());
		mappings.readSrg(files.obfToSrg());
		mappings.readIntermediary(files.intermediary());
		return mappings;
	}

	private static List<String> lines(Path file) throws InputException {
		if (!Files.isRegularFile(file)) throw new InputException("No such file: " + file);
		try {
			return Files.readAllLines(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new InputException("Cannot read " + file + " (" + e + ")", e);
		}
	}

	private static InputException badLine(Path file, int line, String what) {
		return new InputException(file + ", line " + (line + 1) + ": " + what);
	}

	/** ProGuard's format: {@code a.b.Name -> x:} for a class, indented lines for its members, which are skipped. */
	private void readClassNames(Path file) throws InputException {
		List<String> lines = lines(file);
		for (int i = 0; i < lines.size(); i++) {
			String line = lines.get(i);
			if (line.isBlank() || line.startsWith("#") || Character.isWhitespace(line.charAt(0))) continue;
			int arrow = line.indexOf(" -> ");
			if (arrow < 0 || !line.endsWith(":")) throw badLine(file, i, "not a class of a Mojang mappings file");
			forge.put(line.substring(arrow + 4, line.length() - 1).replace('.', '/'), line.substring(0, arrow).replace('.', '/'));
		}
		if (forge.isEmpty()) throw new InputException("No class names in " + file);
	}

	/** TSRG2 from obfuscated to SRG names: members follow their class after one tab, parameters after two. */
	private void readSrg(Path file) throws InputException {
		List<String> lines = lines(file);
		String[] header = lines.isEmpty() ? new String[0] : lines.get(0).split(" ");
		if (header.length < 3 || !header[0].equals("tsrg2") || !header[1].equals("obf") || !header[2].equals("srg")) {
			throw new InputException("Not a tsrg2 file from obf to srg names: " + file);
		}
		int ids = header.length > 3 && header[3].equals("id") ? 1 : 0;
		Map<String, String> current = null;
		for (int i = 1; i < lines.size(); i++) {
			String line = lines.get(i);
			if (line.isEmpty() || line.startsWith("\t\t")) continue;
			String[] words = line.strip().split(" ");
			if (line.charAt(0) != '\t') {
				current = srg.computeIfAbsent(words[0], key -> new HashMap<>());
				continue;
			}
			if (current == null) throw badLine(file, i, "a member before any class");
			boolean method = words.length > 1 && words[1].startsWith("(");
			if (words.length != (method ? 3 : 2) + ids) throw badLine(file, i, "not a tsrg2 member");
			if (method) current.put(words[0] + words[1], words[2]);
			else current.put(words[0], words[1]);
		}
		if (srg.isEmpty()) throw new InputException("No classes in " + file);
	}

	private void readIntermediary(Path jar) throws InputException {
		List<String> lines = table(jar);
		if (lines.isEmpty() || !lines.get(0).equals("v1\tofficial\tintermediary")) {
			throw new InputException("Not a tiny v1 table from official to intermediary names: " + jar);
		}
		Remapper toForge = toForge();
		for (int i = 1; i < lines.size(); i++) {
			String[] words = lines.get(i).split("\t");
			if (words[0].isEmpty() || words[0].startsWith("#")) continue;
			boolean method = words[0].equals("METHOD");
			if (words[0].equals("CLASS") && words.length == 3) {
				String name = forge.getOrDefault(words[1], words[1]);
				intermediaryByForge.put(name, words[2]);
				forgeByIntermediary.put(words[2], name);
			} else if ((method || words[0].equals("FIELD")) && words.length == 5) {
				String owner = words[1];
				String key = method ? words[3] + words[2] : words[3];
				String name = srg.getOrDefault(owner, Map.of()).getOrDefault(key, words[3]);
				members.computeIfAbsent(forge.getOrDefault(owner, owner), each -> new HashMap<>())
						.put(method ? name + toForge.mapMethodDesc(words[2]) : name, words[4]);
			} else {
				throw badLine(jar, i, "not a line of a tiny v1 table");
			}
		}
		if (intermediaryByForge.isEmpty()) throw new InputException("No classes in the table of " + jar);
	}

	private static List<String> table(Path jar) throws InputException {
		if (!Files.isRegularFile(jar)) throw new InputException("No such file: " + jar);
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			ZipEntry entry = zip.getEntry(INTERMEDIARY_TABLE);
			if (entry == null) throw new InputException("No " + INTERMEDIARY_TABLE + " in " + jar);
			return new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		} catch (IOException e) {
			throw new InputException("Not a readable jar: " + jar + " (" + e.getMessage() + ")", e);
		}
	}

	/** Whether Mojang's file names the class of the obfuscated jars. */
	boolean names(String obfuscated) {
		return forge.containsKey(obfuscated);
	}

	/**
	 * From the obfuscated game to Forge's names, for declarations only: the SRG file lists each one under its class, so no
	 * hierarchy is needed.
	 */
	Remapper toForge() {
		return new Remapper(Opcodes.ASM9) {
			@Override
			public String map(String name) {
				return forge.getOrDefault(name, name);
			}

			@Override
			public String mapMethodName(String owner, String name, String descriptor) {
				return srg.getOrDefault(owner, Map.of()).getOrDefault(name + descriptor, name);
			}

			@Override
			public String mapFieldName(String owner, String name, String descriptor) {
				return srg.getOrDefault(owner, Map.of()).getOrDefault(name, name);
			}
		};
	}

	/** @return the class's Intermediary name by its Forge name */
	String intermediaryClass(String name) {
		return intermediaryByForge.getOrDefault(name, name);
	}

	/** @return the class's Forge name by its Intermediary name */
	String forgeClass(String name) {
		return forgeByIntermediary.getOrDefault(name, name);
	}

	/** @return the member's Intermediary name where the class itself is listed with it, else {@code null} */
	String listed(String forgeOwner, String key) {
		return members.getOrDefault(forgeOwner, Map.of()).get(key);
	}
}
