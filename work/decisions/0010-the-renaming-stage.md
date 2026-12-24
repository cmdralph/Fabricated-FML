# 0010: How Forge jars are written again, and what is remembered of it

**Situation.** 0009 says that every Forge jar is written once more with the game's names before anything else looks at it. What one
jar's copy says can depend on other jars: an SRG name with several Intermediary names is chosen by the owner's supertypes, and so are
some of Forge's class changes. Players keep dozens of jars, up to 100 MB each.

**Choice.**

- The copy is made between discovery and the checks, only where `platform.json` names a table. A jar is the original everywhere it is
  named or compared; only what is read is the copy.
- A supertype is looked for in the jar itself, then in the game and the platform, then in all other jars that were found, those of the
  lowest hash first. What the other jars said, or that none knew a class, is kept beside the copy, with the hashes of all of them. A
  later launch asks again only when those differ, and writes the copy again only when an answer does.
- The copy is stored by content, under the original's hash and a name with the table's hash, the build and the side. Nothing is kept of
  a copy whose original, or a jar it asked, changed meanwhile.
- A class that Forge's changes refuse stays as it is and is reported. A jar that can't be written refuses the mods-folder jar it is in,
  with what needs it.
- Classes of the other side are left out, and the checks count them as absent on that side.
- **Client classes.** Intermediary's names have no packages to tell them by. The table lists them (`x` rows): the obfuscated classes of
  the client's jar that the server's lacks, 1,976 on 1.20.1, the same as in the game Fabric Loader renames.
- Each file has its own time and memory limit, several at once.

**Rejected.** *Keying the copy by all other jars:* any update would write every jar again. *Keeping only the answers:* each launch
would open every jar to ask them. *Remembering refusals:* a refused jar is tried again each
launch, so a cause that has gone away is noticed. Such a launch can't trust the cache, as it would write to it. *A list of client classes in its own file:* the table is made at build time from the same jars already.

**Cost,** 55 jars of the pinned corpus on 10 busy cores: the step takes 9 to 15 s once and under 0.3 s after. The copies are stored
uncompressed, as every jar we write is: 910 MB for 574 MB of mods.
