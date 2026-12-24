package io.github.cmdralph.fabricatedfml.forge;

import java.util.concurrent.CompletableFuture;

/**
 * Forge's load stage on a client, where mods read their configs and set themselves up. Forge starts it on a worker as the
 * first reload is made, in the game's constructor, and Forge mods may register during it. Fabric closes the registries
 * only afterwards, as the game begins to run, so the stage waits until they have been opened again. They are closed where
 * Forge's loading ends ({@code ClientModLoaderMixin}).
 */
public final class LoadStage {
	private static final CompletableFuture<Void> OPENED = new CompletableFuture<>();

	private LoadStage() {
	}

	/** On the game's thread, once Fabric has closed the registries. */
	public static void open() {
		Registration.open();
		OPENED.complete(null);
	}

	/** On the worker that runs the stage. */
	public static void run(Runnable stage) {
		OPENED.join();
		stage.run();
	}
}
