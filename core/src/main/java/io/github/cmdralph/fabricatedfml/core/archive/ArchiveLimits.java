package io.github.cmdralph.fabricatedfml.core.archive;

/**
 * Hard limits applied to every untrusted archive.
 *
 * @param maxJarBytes               maximum size of the archive file itself
 * @param maxEntryBytes             maximum uncompressed size of a single entry
 * @param maxTotalUncompressedBytes maximum uncompressed bytes read from one archive in total
 * @param maxEntries                maximum number of entries
 * @param maxListBytes              maximum length of the archive's list of entries, which stays in memory while it is open
 * @param maxCompressionRatio       maximum uncompressed/compressed ratio for entries larger than 1 MiB
 * @param maxNestingDepth           maximum jar-in-jar nesting depth
 */
public record ArchiveLimits(
		long maxJarBytes,
		long maxEntryBytes,
		long maxTotalUncompressedBytes,
		int maxEntries,
		int maxListBytes,
		int maxCompressionRatio,
		int maxNestingDepth) {

	public static final ArchiveLimits DEFAULTS = new ArchiveLimits(
			256L << 20,
			// Flashback ships a 71 MB native library; the total and the compression ratio still bound a bomb.
			128L << 20,
			512L << 20,
			65_536,
			// Yuushya's, of 60,412 entries, takes 6.8 MB.
			16 << 20,
			100,
			// Polymer's bundle nests its packet library four jars deep; a top-level jar's nested jars are bounded
			// in number and bytes whatever their depth.
			8);

	/** Entries smaller than this are exempt from the ratio check (tiny files compress extremely well). */
	public static final long RATIO_CHECK_THRESHOLD = 1L << 20;

	public ArchiveLimits {
		if (maxJarBytes <= 0 || maxEntryBytes <= 0 || maxTotalUncompressedBytes <= 0 || maxEntries <= 0 || maxListBytes <= 0
				|| maxCompressionRatio <= 0 || maxNestingDepth < 0) {
			throw new IllegalArgumentException("Archive limits must be positive");
		}
	}
}
