# 0008: Generate NeoForge's changes to the game's methods

**Choice.** `tools` writes each method NeoForge changes as a *recipe*: the instructions NeoForge adds, and between them which
instructions to copy from the game's own method. By hand only where a mixin of Fabric API no longer fits (`neoforge/hooks.rules` lists
each such method with the reason).

**Before Mixin.** Recipes, added members and superclasses all go into the game's classes before Mixin reads them, by way of the classes
Fabric Loader patches itself. Mixin looks up what a mixin shadows, and a class's members and parents, before any plugin or other mixin
can add them; so mods' mixins that shadow what NeoForge adds failed as long as our members were mixins too. They now find the classes
they were written for, and Fabric mods' ones find the game's code around the additions.

**Evidence.** On 26.3 the corpus fails nearly always for want of code inside the game's methods. There are 2,400 to 2,700 such places
per version, of which 75 to 95 were written by hand. NeoForge's patches touch about 1,650 methods in 735 classes per version; its line
numbers tell them from another 1,200 that only differ because they were compiled again, which stay as they are.

**What a recipe may hold.** No code of Minecraft's: whatever stands on a line NeoForge didn't write has to be a copy, but for jumps,
local variables and frames. Each source method's hash goes with it, and one that isn't as it was at build time is left alone.

**What loads together.** Classes whose hooks share something NeoForge added to the game's state are one unit. A unit loads when a mod
names, uses or overrides what it leads to, or has a mixin into one of its classes; without a known trigger it always loads.

**Fabric mods.** Where an installed Fabric mod's mixin fits the game's method but not NeoForge's, that method stays the game's, and
the report says so. A mod that then lacks a hook is better than a game that doesn't start.

**Rejected.** Writing the hooks by hand: thousands, out of date with each release. Replacing whole classes: see 0003. One mixin per
insertion: many changes are no insertion, and mods' mixins would see the game's code instead of NeoForge's.

**Replaces** the choice in 0003 that members are mixins and hooks written by hand, and 0005 for methods that have a recipe.
