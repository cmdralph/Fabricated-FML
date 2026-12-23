# 0003: Generate what NeoForge adds, write only the hooks

*Replaced by [0008](0008-generate-the-hooks.md): the hooks are generated too, and nothing generated is a mixin any more.*

**Choice.** `tools` compares NeoForge's patched game with Mojang's. Whole added methods and fields become mixins at build time;
superclass changes become a table (`shapes.json`). Only calls NeoForge inserts into existing methods are written by hand, as seams.

**Evidence.** On 26.3 this covers 679 methods and 114 fields in 367 classes without anyone copying them.

**Rejected.** Hand-written mixins for all of it: hundreds, and out of date with each NeoForge release. Replacing whole classes at
launch: Fabric mods' mixins would miss their targets.

**When they load.** All together, whenever a translated mod is installed: NeoForge's own classes call them, so choosing by mod would
save nothing. Only the hooks load by need.

**Consequence.** Generated files hold NeoForge's code (LGPL-2.1) and are never committed. A build needs NeoForge's installer.
