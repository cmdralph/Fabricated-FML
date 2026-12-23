# 0005: Don't generate methods that replace the game's own

*Since [0008](0008-generate-the-hooks.md) such a method is a generated hook, which loads by need like the others.*

**Choice.** The generator leaves out a method NeoForge adds when a class of the game above already has it. A seam has to bring it.

**Evidence.** Taking NeoForge's `handleCustomPayload` switched on half of its networking, and joining a world failed. Such a method
changes what the game does everywhere, and works only with the patches around it. There are 20 to 23 per version.

**Rejected.** Taking those that link: linking says nothing about the patches they rely on.
