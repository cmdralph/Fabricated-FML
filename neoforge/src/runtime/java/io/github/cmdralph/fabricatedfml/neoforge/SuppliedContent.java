package io.github.cmdralph.fabricatedfml.neoforge;

/**
 * A block or item made with a supplier, as NeoForge lets mods make them before what they name is registered. It leaves the game's
 * own field empty then and asks the supplier. Fabric API and Fabric mods read the field, so it is filled once all is there.
 */
public interface SuppliedContent {
	void ffml$fill();
}
