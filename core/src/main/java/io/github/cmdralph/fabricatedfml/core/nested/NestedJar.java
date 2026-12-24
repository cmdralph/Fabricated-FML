package io.github.cmdralph.fabricatedfml.core.nested;

/** One entry of {@code META-INF/jarjar/metadata.json}: the jar bundled at {@code path} and the versions asked for. */
public record NestedJar(String group, String artifact, String range, String version, String path, boolean obfuscated) {
	public NestedJar(String group, String artifact, String range, String version, String path) {
		this(group, artifact, range, version, path, false);
	}

	/** What all copies of one library have in common, whichever jar bundles them. */
	public String library() {
		return group + ":" + artifact;
	}
}
