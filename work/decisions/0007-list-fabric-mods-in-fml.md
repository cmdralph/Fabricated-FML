# 0007: Show Fabric mods to NeoForge mods

**Choice.** FML's mod list gets one class-less mod file with every Fabric mod, under an id and a version FML accepts (`fabric-api`
becomes `fabric_api`, `1.2+26.3` becomes `1.2`, unless a
mod's range names such a build). The other way round nothing changes: Fabric mods never see `neoforge`.

**Evidence.** Our resolver counted Fabric mods as installed, FML checks dependencies again and did not, so a mod whose dependency a
Fabric mod meets failed in FML. The run `on-fabric` proves the fix and fails without it.

**Rejected.** Turning FML's check off: mods also ask `ModList.isLoaded` themselves, and it has to agree with the resolver.

**Open.** A NeoForge mod that finds a Fabric build may call classes only the NeoForge build has. The link check reports it.
