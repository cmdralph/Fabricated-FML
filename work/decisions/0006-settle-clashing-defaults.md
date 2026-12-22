# 0006: Name one of two clashing default methods

**Choice.** NeoForge and Fabric API both add interfaces to the game's classes. Where both bring the same default method, a mixin
names Fabric API's, unless what they do differs. The build fails at a clash nothing settles.

**Evidence.** Seven per version (eight on 26.4.1), among them the particles of a broken block, which disconnected the player.

**Rejected.** Dropping one of the interfaces: mods of its side cast to it. Generating the choice: two of the eight need thought.

**Open.** The check knows the pinned Fabric API. A newer one could bring a clash that only shows in the game.
