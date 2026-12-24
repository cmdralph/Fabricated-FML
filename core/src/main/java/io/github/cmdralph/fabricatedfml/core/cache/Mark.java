package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricatedfml.core.archive.AtomicFiles;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;

/**
 * Says that the game worked which the last launch of a kind led to, and what that launch gave it. A launch takes it away
 * when it begins, so it is there only if the game got that far again.
 */
final class Mark {
	static final String FOLDER = "worked";
	private static final Pattern OUTCOME = Pattern.compile("[0-9a-f]{64}");

	private final Path file;
	private final Path tmp;
	/** Of the last launch: null if that didn't go well. */
	private final String last;

	private Mark(Path file, Path tmp, String last) {
		this.file = file;
		this.tmp = tmp;
		this.last = last;
	}

	/** @param launch tells one kind of launch from another */
	static Mark take(Path root, String launch) {
		Path file = root.resolve(FOLDER).resolve(Hashing.sha256(launch));
		String last = null;
		try {
			if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) == Hashing.sha256("").length()) {
				last = Files.readString(file, StandardCharsets.ISO_8859_1);
			}
			// One that stays would vouch for this launch before it has ended.
			Files.deleteIfExists(file);
		} catch (IOException e) {
			last = null;
		}
		return new Mark(file, root.resolve("tmp"), last != null && OUTCOME.matcher(last).matches() ? last : null);
	}

	String name() {
		return FOLDER + "/" + file.getFileName();
	}

	boolean isThere() {
		return last != null;
	}

	boolean isSame(String outcome) {
		return Hashing.sha256(outcome).equals(last);
	}

	/** Puts it back, for a launch that gave the game {@code outcome}. Without it, the next one only takes longer. */
	Runnable putBack(String outcome) {
		byte[] text = Hashing.sha256(outcome).getBytes(StandardCharsets.ISO_8859_1);
		return () -> {
			try {
				AtomicFiles.writeAtomically(file, text, tmp);
			} catch (IOException e) {
				// As above.
			}
		};
	}
}
