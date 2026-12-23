package io.github.cmdralph.fabricatedfml.neoforge;

/** Whether mods are adding commands that stay on the client, so the game never has to write them for the other side. */
public final class ClientOnlyCommands {
	public static final ScopedValue<Boolean> ADDING = ScopedValue.newInstance();

	private ClientOnlyCommands() {
	}
}
