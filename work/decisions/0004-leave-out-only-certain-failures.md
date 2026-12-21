# 0004: Leave a mod out only when it will certainly fail

**Choice.** A mod is disabled when a check proves it can't load: a link in code NeoForge runs for every mod, a required mixin
without its target, a missing dependency, unreadable metadata, or a feature we don't have. Everything else loads as `UNPROVEN`, with
the reasons in the report.

**Evidence.** Mods often name classes of optional mods, or of the other side, in code that never runs. Real NeoForge loads those.

**Rejected.** Disabling on any unresolved reference: most larger mods would be gone.
