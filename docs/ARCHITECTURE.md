# Architecture

How the pieces fit. The numbered architecture points are in [`KICKOFF.md`](KICKOFF.md), facts with their sources in
[`RESEARCH.md`](RESEARCH.md), choices and what was rejected in [`work/decisions/`](../work/decisions).

## Modules
| Module | Java | Knows | Job |
|---|---|---|---|
| `core` | 17 | nothing about Minecraft or a platform | archive safety, metadata, resolution, access transformers, link and mixin checks, cache, report |
| `loader-bridge` | 17 | Fabric Loader's internals, only here | the entry, the launch, handing mods to Fabric Loader |
| `neoforge/<version>` | 25 | one Minecraft and NeoForge version | the jar players install, and the runtime library in it |
| `tools` | 25 | build time only | coverage of NeoForge's patches, and what is generated from them |
| `testmods`, `harness`, `ci` | 25, Python | | the proof |

`core` learns its platform from `fabricated-fml/platform.json` in the jar.

## A launch
1. Fabric Loader has resolved its mods and creates language adapters. Ours, `EntryAdapter`, runs `Launch`.
2. `Discovery` reads the jars in `mods/` that have NeoForge metadata and no `fabric.mod.json`, and the jars in them; a bundled jar
   for both platforms is a NeoForge mod too. A jar that isn't safe to read is refused with the reason. With no mod, nothing else
   happens.
3. `Resolver` picks versions, orders the mods and leaves out what lacks something. Fabric mods count as installed, under ids and
   versions as NeoForge writes them, and FML's own mod list gets the same ones (`FabricMods`).
4. `Translator` turns each access transformer into a class tweaker in a small jar beside the untouched one, and `Verifier` checks
   links and mixins, also of the libraries a mod bundles, against everything that will run, with what every mod's
   mixins add, Fabric mods' included (`InstalledMods`). A mod that would certainly fail is left out, and what needs it; then
   step 3 again. Doubts only go into the report. An interface that a mixin gives another class, missing or not, is only ever
   the fault of the mod with the mixin (`InterfaceChecks`), not of those whose classes are below. A mixin that Mixin itself only
   leaves out, for a superclass that doesn't fit or a wrong `@Implements`, adds nothing and turns nothing off.
5. The runtime library, the mods and the seams they need go to Fabric Loader as ordinary Fabric mods: entrypoints, class tweakers
   and mixins are its job from here. The report is written.
6. Our `main` entrypoint runs NeoForge's own loading (`CommonModLoader`): construction, registries, registration, configs. The
   setup events follow once Fabric has frozen the registries.

## The runtime library
Added only when a NeoForge mod is there. It holds NeoForge's published classes, unchanged but for what
[`neoforge/runtime.rules`](../neoforge/runtime.rules) drops or redirects, and ours. What NeoForge patches into Minecraft arrives by
- **class tweaker**: access and injected interfaces, generated from NeoForge's own files, and what the member mixins need opened;
- **member mixins**: whole methods, fields, constructors and record components that NeoForge adds, generated from its patched classes.
  A field gets the value NeoForge computes; one that needs a constructor's parameters is set at that constructor's end, a little
  later than on NeoForge. A method that would call something missing is left out, and listed with the reason in `members.json`;
- **shapes**: superclasses, opened sealed classes, nest members and the shells of added constructors, made by a mixin config plugin
  (`ShapePlugin`) from the table the checks use too;
- **by hand**: what [`neoforge/by-hand.txt`](../neoforge/by-hand.txt) lists. Fields and methods are in our mixins, constructors in
  `written/`, since a mixin can't declare one. The build fails when a listed member is missing;
- **seams**: hand-written mixins that call NeoForge's hooks. Each names the triggers that need it and is left out otherwise.

Fabric API does what both platforms have: data packs from mods, commands, dynamic registries. NeoForge's events are fired from its
callbacks. Where both give a class of the game the same default method, Java refuses to call either, so a mixin of ours names one.
The build stops at a clash that none settles (`DefaultClashes`).

Ours compiles against stubs of the patched classes, so a mixin can name what another one adds. Sources are in `neoforge/src/runtime`,
and in `runtime-<first>-<last>` for a range of Minecraft versions.

## Enum constants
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
libraries, the settings, the side, every mod's access transformers, the bundled libraries, and other mods' copies of the jar's own
classes (`KeyParts`, `Translator`). The entry lists the classes of other mods it looked at with their hashes, and a hash of what all
mods' mixins add to the game. Any difference redoes it, as does damage to the entry. Nothing is kept when the game's files could not
be read. A jar that is replaced or written over while the game starts is left out of that launch with all it holds, and the settling
begins again without it. One whose bytes are the same as before may only have got a link or other rights, so the mods are looked at
anew, three times at most. Results are stored only once all mods of a look are checked and every jar is still the one that was found.
What takes time for a large one, writing and hashing its record, counts as work on the jar.
When a broken mod is found, the rest is translated again without it (`Settling`); each such round has entries of its own.

## Damaged and crafted jars
A jar may only lose itself: it never ends the launch, stalls it without end or turns off a mod that has nothing to do with it.
- `SafeArchive` and `Discovery` limit what a jar and all it bundles may unpack to, list and describe. `ClassLimits` refuses a class
  file whose names or lengths no real one has, before it is parsed. Telling mod languages apart reads classes for their names,
  and no more than 16 MB of them and 64 languages for one jar in `mods/`.
- Looking into a jar and checking its mod languages run behind the same `Fence` as the checks of mods. All the language
  jars that one jar in `mods/` brings share its limit, and nothing is kept of one that ran out.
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
- A jar that runs out of time or memory gets a second try, as what was there beside it may have been the reason. When it runs out
  again it is out for the launch, and all begins anew without it and without those found broken so far, which are tried at the end.
  One that did well in between is looked at again beside each mod that is tried, but forgiven three times at most.
- Each step of the settling has to lead to something better, or it might never end. Maven's comparison of odd versions can go round in
  a circle, so all versions of a mod are put in one order first (`Releases`): ordinary ones, among which it has none, before odd
  ones, so that an odd version can't turn two others around. Of the copies that can't load, those that need none of the others go
  first (`Needs`), as the rest may do with an older copy of what they need.
- A circle of load orders costs the jar without whose wishes there would be none (`LoadOrder`). A jar has one vote on a library's
  version, however many ranges it names (`NestedJars`).

This protects the launch from what a jar holds. It is no sandbox: a mod that loads can do what any mod can.

## Building
`scripts/build.sh <version>` fetches the pinned game and NeoForge, generates `.cache/generated/<version>`, then runs Gradle. The
result is in `neoforge/<version>/build/libs/`. `scripts/boot.sh <version> <run>` proves it in the game ([`ci/runs.tsv`](../ci/runs.tsv)).
`scripts/api-check.sh` counts what the platform APIs, and our runtime library, still miss of the game.
`ci/corpus.py` pins and fetches the real mods we measure by, and `scripts/seams.sh` ranks NeoForge's hooks by how many of them need
each ([`SEAMS.md`](SEAMS.md)).
