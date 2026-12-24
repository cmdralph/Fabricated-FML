# 0009: Rename Forge mods completely before anything else looks at them

**Situation.** On 1.20.1 Forge mods name classes as Mojang does and members by SRG names (`m_123_`, `f_123_`). Fabric runs the game in
Intermediary names, and Fabric Loader renames mods in development only. The survey behind this is in `work/legacy/`.

**Choice.** A step in `core` writes each Forge jar once more, with every name in Intermediary, into the cache. All that follows, from
the link checks to the class path, works on that jar as on a 26.x mod. A jar's identity stays the hash of the original. On 26.x the
step doesn't run and costs nothing.

**The table** is made at build time from MCPConfig, Intermediary and the class names in Mojang's mapping file, joined by the
obfuscated names, and shipped (point 14). The generator proves it against the game as Fabric Loader renamed it: each name it gives
has to be there. It has three kinds of rows:

- classes, 7,413;
- members by their SRG name alone, about 64,000. Overrides share an SRG name, so this holds in mods' subclasses too;
- members for which that isn't enough, by owner, name and descriptor. 189 SRG methods have several Intermediary names, because
  Intermediary tells a specialised generic method from its bridge, and names that SRG leaves as they are, such as enum constants, have
  others in Intermediary. The owner is looked up through its supertypes. An override with a descriptor of its own takes the name of
  the method first declared, which its bridge calls.

Names that aren't SRG come from MCPConfig and the game's jar. No member name comes from Mojang's file.

**What is renamed** besides code: signatures, annotations, the names of lambdas' methods, mixins with their targets, selectors and
refmaps, access transformers, class and member names in strings, bundled jars. `ObfuscationReflectionHelper` asks the same table when
the game runs.

**Rejected.** *Intermediary names worked out while classes load:* nothing could be checked before the launch, and each launch would pay.
*Tiny-remapper:* it needs the game in SRG names on its class path, which players don't have, and knows neither the refmaps of Forge
mods nor strings. *A table by SRG name alone:* wrong for 189 methods, which 45 of 55 corpus mods use, and for every enum constant.
