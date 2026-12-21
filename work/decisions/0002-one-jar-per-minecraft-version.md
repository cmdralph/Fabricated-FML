# 0002: One jar per Minecraft version

**Choice.** `neoforge/<version>` builds a jar for exactly one Minecraft version.

**Evidence.** The runtime library, class tweaker and member mixins are generated from one NeoForge build. The four FML lines
differ in public classes (11.0, 12.0, 13.0), and 26.4 changed the registry events.

**Rejected.** One jar with all four: four times the size, and each launch would carry three runtimes it can't use.
