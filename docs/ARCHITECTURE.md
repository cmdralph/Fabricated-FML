# Architecture

How the pieces fit. The numbered architecture points are in [`KICKOFF.md`](KICKOFF.md), facts with their sources in
[`RESEARCH.md`](RESEARCH.md), choices and what was rejected in [`work/decisions/`](../work/decisions).

## Modules
| Module | Java | Knows | Job |
|---|---|---|---|
| `core` | 17 | nothing about Minecraft or a platform | archive safety, metadata, resolution, access transformers, link and mixin checks, cache, report |
| `loader-bridge` | 17 | Fabric Loader's internals, only here | the entry, the launch, handing mods to Fabric Loader |
| `neoforge/<version>` | 25 | one Minecraft and NeoForge version | the jar players install, and the runtime library in it |
| `tools` | 25 | build time only | what is generated from NeoForge's patches, and how much of them that covers |
| `testmods`, `harness`, `ci` | 25, Python | | the proof |

`core` learns its platform from `fabricated-fml/platform.json` in the jar.

## A launch
1. Fabric Loader has resolved its mods and creates language adapters. Ours, `EntryAdapter`, runs `Launch`.
2. `Discovery` reads the jars in `mods/` that have NeoForge metadata and no `fabric.mod.json`, and the jars in them; a bundled jar
   for both platforms is a NeoForge mod too. A jar that isn't safe to read is refused with the reason. With no mod, nothing else
   happens.
3. `Resolver` picks versions, orders the mods and leaves out what lacks something. Fabric mods count as installed, under ids and
   versions as NeoForge writes them, and FML's own mod list gets the same ones (`FabricMods`). A mod that a jar bundles goes with
   the jar's own mod, as its libraries do, unless another mod requires it: what is left of a set of mods made for one another
   may stop the game.
4. `Translator` turns each access transformer into a class tweaker in a small jar beside the untouched one, and `Verifier` checks
   links and mixins, also of the libraries a mod bundles, against everything that will run, with what every mod's
   mixins add, Fabric mods' included (`InstalledMods`). A mod that would certainly fail is left out, and what needs it; then
   step 3 again. Doubts only go into the report. An interface that a mixin gives another class, missing or not, is only ever
   the fault of the mod with the mixin (`InterfaceChecks`), not of those whose classes are below. A mixin that Mixin itself only
   leaves out, for a superclass that doesn't fit or a wrong `@Implements`, adds nothing and turns nothing off.
   A mod that asks whether an object, its class loader above all, is of a type that Fabric has another class for is told what it
   means to ask: the classes that ask go into the small jar with the question answered (`TypeChecks`, the `typeChecks` in
   `platform.json`). A mod that also casts to the type keeps its question, and so do libraries: none that
   was looked at asks.
5. The runtime library, the mods and the seams they need go to Fabric Loader as ordinary Fabric mods: entrypoints, class tweakers
   and mixins are its job from here. The game's classes get NeoForge's changes (below). The report is written.
6. Our `main` entrypoint runs NeoForge's own loading (`CommonModLoader`): construction, registries, registration, configs. The
   setup events follow once Fabric has frozen the registries. NeoForge's own attributes are there before: every mob has them, and
   a Fabric mod names those of its mobs as it starts, so they are registered with the game's (`OwnAttributes`).

## The runtime library
Added only when a NeoForge mod is there. It holds NeoForge's published classes, unchanged but for what
[`neoforge/runtime.rules`](../neoforge/runtime.rules) drops or redirects, and ours. What NeoForge patches into Minecraft arrives by
- **class tweaker**: access and injected interfaces, generated from NeoForge's own files;
- **members**: the fields, methods and constructors that NeoForge adds, always there with a NeoForge mod;
- **hooks**: the game's methods that NeoForge changes, each only when a loaded mod needs it;
- **shapes**: superclasses, sealed and abstract classes made open and concrete, and nest members (`ClassShapes`);
- **by hand**: what [`neoforge/by-hand.txt`](../neoforge/by-hand.txt) lists, in our mixins. The build fails when a listed member is
  missing, or when its mixin has a priority that keeps mods' mixins from changing it;
- **mixins of ours**, for what the generated code can't do beside Fabric API.

Fabric API does what both platforms have: data packs from mods, commands, dynamic registries. It orders the packs of mods by their ids,
so a mixin of ours puts those of NeoForge's mods, and NeoForge's own (the runtime library's), in the order the mods load in, with
NeoForge at its place among them (`ModPacks`). The packs of Fabric mods stay where they are. NeoForge's events are fired from its
callbacks. Where both give a class of the game the same default method, Java refuses to call either, so a mixin of ours names one.
The build stops at a clash that none settles (`DefaultClashes`).

Ours compiles against stubs of the patched classes, so a mixin can name what the platform adds. Sources are in `neoforge/src/runtime`,
and in `runtime-<first>-<last>` for a range of Minecraft versions.

## The game's classes
Members, hooks and shapes go into the game's classes before any class tweaker or mixin
([decision 0008](../work/decisions/0008-generate-the-hooks.md)), because Mixin looks up what a mixin shadows before anything can add it.
- `tools` compares NeoForge's patched game with Minecraft and writes a recipe for each method that differs: NeoForge's instructions,
  with references in the place of those that are the game's (`Recipe`). A recipe file holds the recipes of one class
  (`ClassRecipes`), and no code of the game. It names the game's methods it copies from by a fingerprint, so a method that something
  else changed keeps its code, with a warning. One run of instructions that goes straight through, such as Fabric Loader's calls, is
  taken along (`Original`). A method NeoForge adds keeps its variables where NeoForge has them, since a mod's mixin may name them
  by number. A method that differs only in how it was compiled is no hook: in its variables' slots, the numbers of a switch over
  an enum or the way its jumps run (`CanonicalCode`).
- A constructor of the game's that stays may call a superclass NeoForge replaced. The tables say what it calls there instead
  (`ClassShapes`), and the build fails where that can't be known, or where a field NeoForge adds would stay unset
  (`UnfilledFields`).
- `GamePatches` cooks a class: hooks, then members, then shapes. Mods are checked against what it makes with all hooks, and the game
  gets what it makes with those that are needed, so what is checked is what runs.
- Which hooks are needed says `hooks.json`. The build puts those that only work together into one seam (`HookSeams`) and works
  out what in a mod tells that it needs them: a class it names, a member it uses, a method it overrides, constants it adds to
  an enum, a mixin, or a data file (`Seams`, `FileTriggers`). The same goes for our own mixins (`OwnSeamsCommand`), which are seams with a
  mixin config in `seams.json`. A seam for which the build finds nothing that tells is always there, and so is what
  [`neoforge/hooks.rules`](../neoforge/hooks.rules) names. A class that a mod has a mixin into gets all its hooks.
- A hook can rely on another without being its neighbour: one reads what the other writes. `needs.json` says so, and at a launch a
  hook that relies on one that isn't there stays the game's too (`HookNeeds`): one kept for a mod, or one that patching refused,
  after which the classes are patched again until nothing changes (`PatchedGame`).
- `Launch` writes the classes once for the same mods into the cache, and `GameClasses` hands them to Fabric Loader in the place where it
  keeps the classes it patched itself. A Fabric Loader that isn't as expected ends the launch with a message: the game would run
  without them otherwise. With `allHooks` in the settings every hook loads, which tells a hook that is wrong from one that is missing.
- A Fabric mod's mixin was made for the game's code. `HookClashes` compares what it picks in the game's class and in ours, and leaves out
  each hook that would make it fail, pick something else, or never run because the hooks call another method (`GamePatches.MOVED`)
  or, for one that only its name leads to, none any more (`GamePatches.UNCALLED`, `UncalledMethods`).
  Code the game runs only while it is developed counts for neither side, and a mod's own call of such a method counts where it
  runs without that method (`MixinCalls`).
  Where that can't be told, the method may not change at all: a handler takes a variable that isn't found anywhere it picks in the
  game's code, or not at a place where Mixin makes up the variables, or takes variables of a mod that Loader runs by Mixin's rules of
  before 0.10.0, which aren't ported.
  The player is told. What Fabric API's mixins and ours clash with is decided at build time in
  [`neoforge/hooks.rules`](../neoforge/hooks.rules): a hook that stays the game's or that always loads, a call that is redirected, a
  call of the game's that is made beside the one NeoForge has in its place, or a variable NeoForge dropped that a mixin names. The
  build stops at a clash without a rule (`HookCheck`).
- A member that NeoForge adds and a Fabric mod's mixin adds too is left to the mixin, and the player is told where the config's
  plugin may skip that mixin. A default method of NeoForge's interfaces
  that such a mixin hides with a method for its own use gets a copy of its call in the class (`HiddenDefaults`).
- Where a method stays the game's, a mixin of ours has to do what NeoForge does there. The build compares what NeoForge calls in
  such a method with what ours does, and stops at a call that is lost unless [`neoforge/lost.txt`](../neoforge/lost.txt) says why
  that is well (`LostCalls`). It stops the same way at a member of NeoForge's that a mod may name and the game's class gets from
  nowhere (`MissingMembers`).
- Each of our own mixins is held against the game's classes of either side as they are at launch, without the optional hooks, with
  each of them and with all. The build stops at one that wouldn't apply, and at one that no config lists (`OwnMixinCheck`).
- A mod's mixin was made for NeoForge's code. Where the method stays the game's, an `@Inject` or `@ModifyVariable` at NeoForge's form
  of a call is moved to the game's form of the same call (`MovedPoints`). Which calls those are is worked out by the build and
  lies in `calls.json` (`PlatformCalls`).

## Networking
Payloads and their codecs are Fabric's. NeoForge's handshake runs beside Fabric's, as a configuration task that goes before
Fabric API's own, so it is settled whether a client knows NeoForge before anything is sent: it does if it answers NeoForge's
question for its channels.

A client that doesn't is not sent what only NeoForge can read (`OtherClients`), and keeps all that Fabric mods add:
- NeoForge's own entries in the registries Fabric API syncs, and a registry in which only the game's are left then. Entries
  of mods stay, so Fabric API turns the client away for them as ever.
- Tags of the registries that NeoForge and its mods made, and NeoForge's entries in the other tags.
- NeoForge's entity attributes, on entities and on items; its argument types in the command tree; its slot displays in recipes,
  which become empty slots.

A client numbers what it is sent as the server says and counts its own on from there, so entries can only be left out at the end.
`RegistryOrder` numbers NeoForge's entries after those of all mods before the registries close.

A client that claims to know NeoForge and doesn't is sent what it can't read, which ends its own connection only.

## Enum constants
A constant that the platform itself adds to an enum of the game's comes with the members, behind the game's own, which keep
their numbers (`EnumConstants`).

Mods name a file of constants that they add to enums. `Discovery` reads it with FML's rules (`EnumFile`), and `Verifier`
checks each entry on bytes against the enum and the mod's classes (`EnumChecks`), as a fault would stop the game when the
enum's class loads. What the game's extensible enums allow is in `fabricated-fml/enums.json`, which the build writes from
NeoForge's patched game. A few enums are abstract in the game and not in NeoForge's: the table says what the patch does to
them (`EnumPatch`: the methods' bodies, and the constructor and field where nothing else adds them), and an enum for which
the build can't read this takes no constants. The launcher puts an empty mixin for each enum in a jar beside the runtime
library and hands the list of constants over in memory (`EnumPlan`, `LaunchState`): a file of it on the class path could be
any mod's. `EnumPlugin` writes the code FML's `RuntimeEnumExtender` writes into the class (`EnumExtender`), so names,
ordinals, arguments and `getExtensionInfo` are NeoForge's. What mods add to one enum is weighed by jar in the mods folder
(`EnumClashes`), in one pass, as nothing stops it after a time. Where they add more code to an enum than its initialiser can
hold, those that add the most are left out. A constant's name starts with its mod's id, so of the others that add one name,
the one with the longest id keeps it, unless it can't be there without another of them, which then does. Entries for an
enum that nobody has count for nothing. Where the game's own code can't take a constant it didn't make, a mixin of ours does
what NeoForge's patch does.

## Mod languages
A jar may bring a language loader of its own, as Kotlin for Forge does: a library (`FMLModType: LIBRARY`, or a bundled jar with
neither metadata nor type) that lists an `IModLanguageLoader`. NeoForge looks nowhere else, so neither does Fabricated-FML.
- `ModLanguages` reads each one's name from its class and its version from the class or the manifest, without running it. A jar
  where that can't be done is refused. Of each name the newest is taken, where FML takes whichever it happens to read last, and
  the platform's own are not replaced. A jar of which one language is replaced is not used for its others either, as its older
  class might be the one that runs. The resolver checks `modLoader` and `loaderVersion` against these.
- Before mods are settled, each language class is linked against all it will run with (`LanguageCheck`). One that can't be
  loaded, or is no `IModLanguageLoader`, is left out with a reason, so that only mods written in it are. A class of a
  mod, or of a library that only a mod bundles, doesn't count: whether that mod loads isn't known yet. The copy of a library
  it is linked against may not be the one used in the end; a language that then can't be made gets the stand-in below.
- Which languages there are depends on the mods that load, and is settled with them: what a mod bundles goes with it, so a
  mod that is turned off or left out has no say in a language's or a library's version. What a jar that is no mod bundles is
  always there. Of the bundled copies of one library one is used, chosen as for any other, whether or not a copy brings a
  language: a copy that isn't used brings none, and a mod that asks for another version is turned off. One whose language is
  replaced by another jar's stays on the class path as a library, after the languages that are used.
- Before the language's jar goes a jar of the classes that call module layers, redirected as the runtime library's are
  (`LanguageOverlay`, the `redirects` in `platform.json`). The redirects name methods of the JDK only, and apply to every
  language.
- Its packages get the version in its manifest, which Knot leaves out.
- The jars go on the class path in one order, which the checks read them in too (`ClassPath`): the runtime library, the mods
  in load order, then the libraries, each language's after what redirects it. A class or file in several comes from the first,
  so a mod sees its own before a library's.
- The mixin configs that the manifest of a library names (`MixinConfigs`), a language's jar or not, are registered with
  Fabric Loader. Those of a library that a mod brings are checked with that mod. Mixin reads a config by its name from the class
  path, so one is left out, and the player told, where a mod or an earlier library has another file of that name. That is known
  before anything is checked (`LibraryCheck.shadowing`), so such a config is neither checked nor counted.
- A library that no mod brings (a language's jar, a jar in `mods/` that carries one, and what such a jar bundles) is looked
  at by itself (`LibraryCheck`), as no mod's check covers it: the seams its code and files need count like a mod's, a
  mixin config that can't be applied is left out and the player told, and what its other mixins add to classes is there
  when the mods are checked. It is checked against the game, the platform, the Fabric mods and what all such libraries add
  to classes, not against what the platform's mods add or open. What only a left-out config would add doesn't count. Its
  code is not linked.
- FML is handed its own two loaders and the chosen ones (`LanguageLoaders`), not all that the class path lists. It catches
  nothing a jar's loader throws, so its calls of `loadMod` and `validate` go through ours, and a loader that can't be made, or
  isn't what was read, has a stand-in: only its own mods do nothing, which the player is told and the report and the world
  guard count as missing.
- A `ModLoadingException` from a jar's loader is kept: it is how a mod's own failure ends the launch on NeoForge, in
  `javafml` too. The report and the world guard are told of each mod that NeoForge gives up on by name (`LoadingFailures`). Of
  what else ends a launch there, such as any other exception from the container a jar's loader made, the log alone tells.

## The world guard
`fabricated-fml-mods.json` in a world's folder lists the translated mods it was last played with (`WorldRecord`). New ones are added
as its server starts, missing ones leave the list once the world has loaded (`WorldRecorder`). Before a world is opened, or optimized,
it is compared with the mods of this launch: a client asks (`MissingModsScreen`), a dedicated server stops before it reads the world,
until `confirmedMissingMods` in the settings names the mods. That list counts for servers only, and one that has done its work is
pointed out at each start. A Fabric mod of the same id counts as the mod; a bundled mod goes with the one that brings it. This code
is in the jar itself, not in the runtime library, so it also works once the last NeoForge mod is gone. It uses no class of NeoForge;
the build checks that.

## The cache
`.fabricated-fml/cache/` in the game folder. An entry's key covers the jar, this build, all versions, the launcher's
libraries, the settings, the side, every mod's access transformers, the bundled libraries with those of their mixin configs that
are shadowed, and other mods' copies of the jar's own classes (`KeyParts`, `Translator`). The entry lists the classes of other mods it looked at with their hashes, and a hash of what all
mods' mixins add to the game. Any difference redoes it, as does damage to the entry. Nothing is kept when the game's files could not
be read. A launch that finds everything there goes on where it can't write: the report and the record of what Fabric mods do
to the game are only warned about, and an index that can't be saved stays as it was. Whatever the game loads classes from and
can't be written ends the launch (`CacheException`), if it isn't there already. A jar that is replaced or written over while the game starts is left out
of that launch with all it holds, and the settling begins again without it. One whose bytes are the same as before may only have got a link or other rights, so the mods are looked at
anew, three times at most. Results are stored only once all mods of a look are checked and every jar is still the one that was found.
What takes time for a large one, writing and hashing its record, counts as work on the jar.

A launch reads each file of the cache that it uses once and compares it with its hash; a damaged one is made again like one that is
missing. Only a launch of the same kind as the last one doesn't, if the game worked then (`TranslationCache.trust`): of the same kind
with the same mods, libraries, game and settings, and it worked if the client was closed or the server stopped without a crash and no
mod failed while loading (`GameWorked`). It believes the hashes the index remembers for files whose size and times are as they were.
The file `worked` that allows this is taken away as a launch begins, so after a crash the next one reads everything. A launch that
trusts the cache may store nothing there and has to give the game just what the last one did; until that is certain, nothing is
handed to Fabric Loader. If anything goes another way, all is done once more by reading the files. What was found out about a jar
is kept only if its copy is still as it was found. So nothing is ever made from a damaged file and kept, nor a mod blamed for one
for good. Unseen stays a file that is damaged with its size and times unchanged while all else is the same, until the game crashes
over it once. The game may take it for something else, a lost connection for one, and be closed as usual; so every tenth launch in a
row reads everything whatever came before. The index remembers only files that are on the disk for certain (`Written`), also those another launch left.
On Windows a damaged file that another running game holds open can't be made again: the launch ends and says so.

When a broken mod is found, the rest is translated again without it (`Settling`); each such round has entries of its own.
A library that no mod brings has an entry too, so a later launch doesn't read its classes. Its key covers the jar, which of its
configs are shadowed, what a mod's covers for all mods alike, what the platform, the Fabric mods and these libraries open and add, and other jars' copies
of the library's own classes where theirs is the one used; the classes of others that were looked at are listed with their
hashes, as for a mod. What its own configs add is kept in an entry of its own, which the others' don't change. A library
that is refused for its interfaces or names has its entry too; the limit on interfaces is applied again to what the entries say.

## Damaged and crafted jars
A jar may only lose itself: it never ends the launch, stalls it without end or turns off a mod that has nothing to do with it.
- `SafeArchive` and `Discovery` limit what a jar and all it bundles may unpack to, list and describe. `ClassLimits` refuses a class
  file whose names or lengths no real one has, before it is parsed. Telling mod languages apart reads classes for their names,
  and no more than 16 MB of them and 64 languages for one jar in `mods/`.
- Java reads a manifest and signature files whole, with no such limits, and for the manifest each time it is asked about a jar
  that it could not read it from. So `SafeArchive` reads them first and refuses a jar where they aren't as long as their
  headers say. It refuses a folder named like a class too: the game's class loader would give nothing from it for another
  mod's class of that name. And it asks Java whether it uses the jar at all: with a manifest that it can't make sense of, it
  leaves the jar out and says nothing. Before that it refuses one that costs Java too much, as do the files of
  a signature, which Java reads in the same way: `ManifestCost` counts their length, the warnings Java would print, the names it
  would compare and the places in a class path as one sum, which may not be more for a jar with all it bundles.
- What the game reads by name from the class path, as mixin configs and refmaps, is checked in the copy that Java gives
  (`SafeArchive.readFromClassPath`), which may be one for its version. What Fabric Loader reads from a jar's file is read as
  the jar has it.
- Looking into a jar and checking its mod languages run behind the same `Fence` as the checks of mods. All the language
  jars that one jar in `mods/` brings share its limit, and nothing is kept of one that ran out.
- So does looking at the libraries that no mod brings, with a limit of its own for each jar in `mods/`. One that runs out
  stays on the class path, but none of its mixin configs is used and the player is told.
- `Fence` runs all work on a jar in the mods folder within 15 seconds of processor time and 64 MB of results, which the members of its
  classes count into. The slowest real mod takes about one second, three on a busy computer, and the largest gives 13 MB. When memory
  runs out, the checks that are left run again one by one, and the jar that fills it alone is refused.
- `Budget` ends most needless work earlier, with a warning instead of a refusal.
- What one jar gives others to look at is limited where it comes from, as is how many interfaces its mixins give to classes. Such
  interfaces are followed only where something isn't found without them, and no more than 256 for a class; real mods reach 17.
  Of a class file over 1 MB only the name, superclass and interfaces are read. No more than 1024 supertypes of a class are
  followed. Past any of these nothing counts as missing, and a seam counts as needed.
- No mod stays out because of one that isn't there itself. `Settling` drops what can't work until the rest can. Then it tries each
  jar that is out beside those that are in, whatever the reason was, and keeps it where that works. Such a try checks only the new
  mods; the others are checked once for all that fit. `Explanation` finds the reasons at the end, for what is there then.
  What was found wrong with a mod by itself, where not all of that was there, is looked for again beside it before it is told,
  with copies of what it needs that it can use, and for three mods of a jar at most: each look may take a jar's whole time.
  For the others the player reads that this was found beside other mods, and which mods of the jar can't be loaded.
- A jar that runs out of time or memory gets a second try, as what was there beside it may have been the reason. When it runs out
  again it is out for the launch, and all begins anew without it and without those found broken so far, which are tried at the end.
  One that did well in between is looked at again beside each mod that is tried, but forgiven three times at most.
- Each step of the settling has to lead to something better, or it might never end. Maven's comparison of odd versions can go round in
  a circle, so all versions of a mod are put in one order first (`Releases`): ordinary ones, among which it has none, before odd
  ones, so that an odd version can't turn two others around. Of the copies that can't load, those that need none of the others go
  first (`Needs`), as the rest may do with an older copy of what they need.
- Mods load in the order NeoForge gives them: after what their `ordering` names, and else by their places in hash maps, which
  FML's sorter starts from (`LoadOrder`). Mixins are applied and data packs laid over one another in it, so mods that meet there
  do so as on NeoForge. FML fills such a map three times, by the ids of its files' first mods and the module names of libraries:
  with the files of the game, NeoForge and the mods folder; with these and the bundled jars that its locator takes; and with the
  files whose mods it lists. It keeps the newest file of each id each time. So libraries count, though they have no place among
  the mods, and so does the order in which the locator takes the bundled jars, which again comes from hash sets of what their
  lists say (`JarSelection`, ported from JarJar). What each jar is and bundles is read when it is scanned (`JarTree`), and what
  NeoForge's own jar bundles, at build time (`bundled.json`, from the jar as published). A jar for both platforms, which Fabric
  Loader loads, is in the maps too and keeps its place, as Fabric mods under the ids of its mods. A mod that the maps don't hold,
  as one bundled by a jar that isn't loaded, goes last. Where FML takes one of two alike by chance, this takes the one of the
  first jar by name. FML's sorter in the game starts from that same list, and the other Fabric mods behind it. What a Fabric jar's
  NeoForge side itself asks to load before or after is not read.
- A circle of load orders costs the jar without whose wishes there would be none (`LoadOrder`). A jar has one vote on a library's
  version, however many ranges it names (`NestedJars`).

This protects the launch from what a jar holds. It is no sandbox: a mod that loads can do what any mod can.

## Building
`scripts/build.sh <version>` fetches the pinned game and NeoForge, generates `.cache/generated/<version>` with the programs of `tools`
(`tweaks`, `members`, `hooks`, `hookseams`, then the tables), then runs Gradle. What was left out and why is in `members/members.json` and
`hooks/listing.json` there. The
result is in `neoforge/<version>/build/libs/`. `scripts/boot.sh <version> <run>` proves it in the game ([`ci/runs.tsv`](../ci/runs.tsv)).
`scripts/api-check.sh` counts what the platform APIs, and our runtime library, still miss of the game.
`ci/corpus.py` pins and fetches the real mods we measure by, and `scripts/seams.sh` ranks NeoForge's hooks by how many of them need
each ([`SEAMS.md`](SEAMS.md)).
