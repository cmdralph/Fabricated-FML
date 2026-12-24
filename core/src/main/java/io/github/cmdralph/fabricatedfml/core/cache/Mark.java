package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import io.github.cmdralph.fabricatedfml.core.archive.AtomicFiles;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;

/**
 * Says that the game worked which the last launch led to, of what kind that launch was and what it gave the game. Each
 * launch takes it away when it begins, so it is there only if the game got to its end since.
 */
final class Mark {
	static final String FILE = "worked";

	private final Path file;
	private final Path tmp;
	private final String kind;
	/** The hash of what the last launch gave the game: null if it was of another kind or didn't go well. */
	private final String last;

	private Mark(Path file, Path tmp, String kind, String last) {
		this.file = file;
		this.tmp = tmp;
		this.kind = kind;
		this.last = last;
	}

	/** @param launch tells one kind of launch from another */
	static Mark take(Path root, String launch) {
		Path file = root.resolve(FILE);
		String kind = Hashing.sha256(launch);
		String last = null;
		try {
			if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) == 2L * kind.length()) {
				String text = Files.readString(file, StandardCharsets.ISO_8859_1);
				if (text.startsWith(kind)) last = text.substring(kind.length());
			}
			// One that stays would vouch for this launch before it has ended.
			Files.deleteIfExists(file);
		} catch (IOException e) {
			last = null;
		}
		return new Mark(file, root.resolve("tmp"), kind, last);
	}

	boolean isThere() {
		return last != null;
	}

	boolean isSame(String outcome) {
		return Hashing.sha256(outcome).equals(last);
	}

	/** Puts it back, for a launch that gave the game {@code outcome}. Without it, the next one only takes longer. */
	Runnable putBack(String outcome) {
		byte[] text = (kind + Hashing.sha256(outcome)).getBytes(StandardCharsets.ISO_8859_1);
		return () -> {
			try {
				AtomicFiles.writeAtomically(file, text, tmp);
			} catch (IOException e) {
				// As above.
			}
		};
	}
}
