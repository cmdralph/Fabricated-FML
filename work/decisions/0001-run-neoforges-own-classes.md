# 0001: Run NeoForge's published classes, not a rewrite

**Choice.** The runtime library is NeoForge's universal jar, FML's loader and the event bus as published. `neoforge/runtime.rules`
drops what only NeoForge's launcher uses and redirects the few calls Fabric does differently. Every rule must match something, so
a NeoForge update that changes one fails the build.

**Evidence.** Mods link against thousands of these members. NeoForge's code needs its patches, not its launcher: only `FMLLoader`
and `BuiltInLanguageLoader` had to be replaced.

**Rejected.** Writing the API again on Fabric API (Kilt's and Porting Lib's way): much more code, and different behaviour in the
details. Shipping a patched Minecraft: not allowed, and it would break Fabric mods.
