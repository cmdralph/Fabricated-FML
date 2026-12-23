package io.github.cmdralph.fabricatedfml.core.translate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;

/**
 * What a mod asks of the platform with its JSON files alone, without a class that says so. A trigger is written
 * {@code file:<root>[/<folder>][#<text>|<text>...]}: the root is {@code data} or {@code assets}, the folder is the one below
 * the namespace, or any where it is left out, and with texts a file counts only if it has one of them as a whole string, be
 * it a key or a value. A folder that ends like a JSON file is that file alone, and {@code pack.mcmeta} in place of a
 * root is that file.
 */
public final class FileTriggers {
	public static final String PREFIX = "file:";
	private static final String PACK = "pack.mcmeta";
	/** A file larger than this isn't searched. */
	private static final int MAX_FILE = 1 << 20;
	/** The bytes of one jar's files that are searched at most; large mods have a small part of it. */
	private static final long MAX_SEARCHED = 64L << 20;

	/** @param path below the namespace: a folder with a slash at its end, a file, or empty */
	private record Rule(String trigger, String root, String path, List<byte[]> texts) {
		static Rule of(String trigger) {
			String rule = trigger.substring(PREFIX.length());
			int text = rule.indexOf('#');
			String path = text < 0 ? rule : rule.substring(0, text);
			int slash = path.indexOf('/');
			String root = slash < 0 ? path : path.substring(0, slash);
			String below = slash < 0 ? "" : path.substring(slash + 1);
			return new Rule(trigger, root.equals(PACK) ? root : root + '/', below.isEmpty() || isJson(below) ? below : below + '/',
					text < 0 ? List.of() : Stream.of(rule.substring(text + 1).split("\\|"))
							.map(one -> ('"' + one + '"').getBytes(StandardCharsets.UTF_8)).toList());
		}

		boolean covers(String entry) {
			if (root.equals(PACK) || !entry.startsWith(root)) return entry.equals(root);
			int namespace = entry.indexOf('/', root.length());
			if (namespace < 0) return false;
			return isJson(path) ? entry.substring(namespace + 1).equals(path) : entry.startsWith(path, namespace + 1);
		}
	}

	private final List<Rule> rules;

	/** @param triggers those of the seams; the ones for files count */
	public FileTriggers(Collection<String> triggers) {
		rules = new TreeSet<>(triggers).stream().filter(trigger -> trigger.startsWith(PREFIX)).map(Rule::of).toList();
	}

	/**
	 * Adds the triggers a jar's files hit to {@code hit}. Where one can't be told, since a file is too large to search, it
	 * counts as hit: a seam too many does less harm than one too few.
	 */
	public void collect(SafeArchive jar, Set<String> hit) {
		collect(jar, hit, null);
	}

	/** @param unread told about the files that can't be searched, which then don't count; null for them to count */
	public void collect(SafeArchive jar, Set<String> hit, Consumer<String> unread) {
		List<Rule> open = new ArrayList<>(rules);
		open.removeIf(rule -> hit.contains(rule.trigger()));
		long searched = 0;
		for (String entry : jar.entryNames()) {
			if (open.isEmpty()) return;
			if (!isJson(entry) && !entry.equals(PACK)) continue;
			Fence.check();
			List<Rule> here = open.stream().filter(rule -> rule.covers(entry)).toList();
			if (here.isEmpty()) continue;
			byte[] file = null;
			if (here.stream().anyMatch(rule -> !rule.texts().isEmpty())) {
				file = searched <= MAX_SEARCHED ? read(jar, entry) : null;
				if (file == null && unread != null) unread.accept(entry);
				searched += file == null ? 0 : file.length;
			}
			for (Rule rule : here) {
				if (!rule.texts().isEmpty() && (file == null ? unread != null : !hasAny(file, rule.texts()))) continue;
				hit.add(rule.trigger());
				open.remove(rule);
			}
		}
	}

	private static boolean isJson(String path) {
		return path.endsWith(".json");
	}

	/** A file's bytes, or null where it is too large or broken. */
	private static byte[] read(SafeArchive jar, String entry) {
		if (jar.declaredSize(entry) > MAX_FILE) return null;
		try {
			return jar.read(entry, MAX_FILE);
		} catch (ArchiveException e) {
			return null;
		}
	}

	private static boolean hasAny(byte[] file, List<byte[]> texts) {
		for (int start = 0; start < file.length; start++) {
			if (file[start] != '"') continue;
			for (byte[] text : texts) {
				if (hasAt(file, start, text)) return true;
			}
		}
		return false;
	}

	private static boolean hasAt(byte[] file, int start, byte[] text) {
		if (start + text.length > file.length) return false;
		for (int i = 1; i < text.length; i++) {
			if (file[start + i] != text[i]) return false;
		}
		return true;
	}
}
