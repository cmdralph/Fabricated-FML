package io.github.cmdralph.fabricatedfml.core.translate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;

/**
 * What a mod asks of the platform with data files alone, written {@code data:<kind>}. A kind is a folder, as in
 * {@code data/<namespace>/<kind>/...json}, or, with a colon in it, a key that any data file may hold.
 */
public final class DataTriggers {
	public static final String PREFIX = "data:";
	/** A data file larger than this isn't searched; the mod is taken to have the key. */
	private static final int MAX_FILE = 1 << 20;
	/** The bytes of one jar's data files that are searched at most; large mods have a small part of it. */
	private static final long MAX_SEARCHED = 64L << 20;

	private record Key(String trigger, byte[] text) {
	}

	private final List<String> folders = new ArrayList<>();
	private final List<Key> keys = new ArrayList<>();

	/** @param triggers those of the seams; the ones for data files count */
	public DataTriggers(Collection<String> triggers) {
		for (String trigger : new TreeSet<>(triggers)) {
			if (!trigger.startsWith(PREFIX)) continue;
			String kind = trigger.substring(PREFIX.length());
			if (kind.indexOf(':') >= 0) keys.add(new Key(trigger, ('"' + kind + '"').getBytes(StandardCharsets.UTF_8)));
			else folders.add(kind);
		}
	}

	/**
	 * Adds the triggers a jar's data files hit to {@code hit}. Where one can't be told, it counts as hit: a seam too many
	 * does less harm than one too few.
	 */
	public void collect(SafeArchive jar, Set<String> hit) {
		if (folders.isEmpty() && keys.isEmpty()) return;
		long searched = 0;
		List<Key> open = new ArrayList<>(keys);
		open.removeIf(key -> hit.contains(key.trigger()));
		for (String entry : jar.entryNames()) {
			Fence.check();
			int namespace = entry.startsWith("data/") && entry.endsWith(".json") ? entry.indexOf('/', "data/".length()) : -1;
			if (namespace < 0) continue;
			for (String folder : folders) {
				if (entry.startsWith(folder + "/", namespace + 1)) hit.add(PREFIX + folder);
			}
			if (open.isEmpty()) continue;
			byte[] data = null;
			long size = jar.declaredSize(entry);
			if (size <= MAX_FILE && searched <= MAX_SEARCHED) {
				try {
					data = jar.read(entry, MAX_FILE);
				} catch (ArchiveException e) {
					// Taken to have it, below.
				}
			}
			searched += data == null ? 0 : data.length;
			byte[] file = data;
			open.removeIf(key -> {
				if (file != null && !contains(file, key.text())) return false;
				hit.add(key.trigger());
				return true;
			});
		}
	}

	private static boolean contains(byte[] file, byte[] wanted) {
		for (int start = 0; start <= file.length - wanted.length; start++) {
			int matched = 0;
			while (matched < wanted.length && file[start + matched] == wanted[matched]) matched++;
			if (matched == wanted.length) return true;
		}
		return false;
	}
}
