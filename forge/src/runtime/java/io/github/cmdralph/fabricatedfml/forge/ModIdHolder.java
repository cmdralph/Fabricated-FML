package io.github.cmdralph.fabricatedfml.forge;

/** Forge's tag appender knows the mod it writes for, which the game's constructor cannot be told. */
public interface ModIdHolder {
	void ffml$modId(String modId);
}
