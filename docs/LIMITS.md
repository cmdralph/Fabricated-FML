# Known limits

What doesn't work as on NeoForge, or not yet, on the four 26.x versions; what differs on 1.20.1 has [its own part](#forge-on-1201). Each was found by a review, a test or a mod of the corpus. What
stops a mod from loading is told to the player in the report; the rest of this list is what the report can't know.

## Mods that stay off
- Mods for FML's launcher: class processors, launch plugins, mod locators, dependency locators (libx, mafglib, and AnvilLib, which
  AnvilCraft needs).
- Loaders and ports of Fabric for NeoForge (Sinytra Connector, Forgified Fabric API) work inside NeoForge's launcher too. Connector
  Extras loads, but there is nothing here for it to add to.
- Mods that ask for FML's `dependencyOverrides`.
- FML picks among copies of a language by the version in their file name; we ask the language's own `version()`. A language is linked
  against a library copy that may not be the one a mod brings later.
- Mixins that a config's plugin adds in code are not checked before the game runs (Structure Gel API).
- A library that names a `MixinConnector` in its manifest instead of its mixin configs gets no mixins.
- A jar for NeoForge that still holds a `fabric.mod.json` is a Fabric mod to Fabric Loader, which then asks for what that file
  says (tweakerge).

## NeoForge's code inside the game's methods
- A generated hook is left out where a mixin of an installed Fabric mod would no longer apply. The report says so for each mod, and
  the game's log names the methods.
- A Fabric mod that accepts a Fabric Loader older than 0.12 keeps every change out of a method whose local variables it takes.
- A method that NeoForge adds is left out where a Fabric mod's mixin writes one of its name and asks for `@Overwrite`. It is missing
  if the config's plugin then skips the mixin, which is reported, or if Mixin drops the mixin of a config that isn't required for a
  reason other than its superclass or `@Implements`, which isn't.
- Hooks load for what a mod's code, files and mixins name. Not seen: NeoForge-only keys in a data pack that the player adds, and
  reflection. The setting `allHooks` loads every hook.
- The game's own code doesn't ask an entity or block entity that overrides `getType()` (26.3, 26.4).
- A Fabric mod's private mixin method that isn't `@Unique` and has the name of a default method of NeoForge's still hides it.
- A Fabric mod that calls a constructor NeoForge replaced leaves the field unset that NeoForge added.
- Fabric API's `ClientCommands.refreshCommandCompletions` doesn't work on 26.4: the game doesn't note the packet it reads.
- The enums `DamageScaling`, `DeathMessageType` and `DamageEffects` can't be extended through NeoForge's constructors.
- A mod's mixin that looks for NeoForge's code inside a method of the game doesn't find it where a mixin of ours does the same job, or
  where the method stays the game's. An `@Inject` or `@ModifyVariable` that names NeoForge's form of a call the game has too is moved
  to the game's; other injections aren't, since what they are handed would differ.
- Where a hook is left out, what NeoForge adds beside it has no effect: the setters for how an entity is tracked, for one, when a Fabric
  mod's mixin keeps the method that reads them the game's.

## Blocks, items and entities
- A block is removed before its tool takes damage.
- Only blocks of the climbable tag can be climbed: what NeoForge asks a block itself about that isn't asked.
- An axe posts no `BlockToolModificationEvent` and doesn't ask a block what it turns into; NeoForge's data maps count
  (26.1.2, 26.2).
- Fluid interactions that NeoForge mods register don't happen (26.3, 26.4).
- After NeoForge's use events the game's handling of use components stays, and the adventure mode check comes before the event.
- The three-argument `hurtAndBreak` doesn't pass on the mob.
- Hoppers prefer a container entity to a block that only has a capability. While a mod with item capabilities is installed, an idle hopper
  makes one more search for entities.
- Fluid types: no `LivingBreatheEvent` or `LivingDrownEvent` for an eye in a fluid that only a Fabric mod's tag makes one to drown in.
- On 26.4 a fluid that sets none of NeoForge's properties, and isn't named after a NeoForge mod, goes by the game's tags as a Fabric
  mod's does.
- NeoForge's gliding attribute can make a player glide, but taking it away doesn't keep one with an elytra on the ground
  (26.2 to 26.4).
- Particles of sprinting and landing don't get NeoForge's block position. On 26.3 only the particles are skipped after a block's own
  landing effects, where NeoForge returns.

## On the screen
- A HUD layer of a mod between hearts and armour, or between a vehicle's health and the air, is drawn after both.
- `RegisterGuiLayersEvent` is posted on the first frame of the HUD.
- Stencil tests on pipeline snippets, and FML's early loading screen.
- The overlay inside a block doesn't know the level on 26.2 and 26.3.
- Moving blocks, a block's outline and the cracks on it ask a model whether it is translucent without its level and place.
- Injections of other mods within `ItemStack#addAttributeTooltips` are skipped while a mod adds tooltip appenders between the game's
  lines.
- Creative tabs of mods are ordered and paged by Fabric API, by their ids: `withTabsBefore` and `withTabsAfter` don't order them.
- The search in a mod's creative tab knows new tags of the server only once the tab is built again (26.3, 26.4).
- `KeyMapping.set` and `click` reach only the keys whose context is active, as on NeoForge, so that with a screen open they press
  none of the game's controls. `setDown` on a control does.

## Networking
- An optional NeoForge payload doesn't reach the Fabric port of the same mod.
- Channels that a NeoForge client registers while playing reach only Fabric's networking.
- Payloads without a channel are not dropped from bundles.
- NeoForge's checks of extended enums and feature flags can turn away a client.
- NeoForge's own sync of registries beside Fabric's is not tested, nor are extra pongs and synced server configs.
- Neither a NeoForge client on our server nor our client on a NeoForge server is tested. Fabric API's check no longer turns a client
  without Fabric API away over NeoForge's own entries.
- A client without NeoForge (vanilla, or Fabric without this mod) gets in only while no mod adds content it would need. In
  recipes it is shown an empty slot where NeoForge's is a fluid, and it gets no tags of a NeoForge mod's own registries,
  even if a Fabric port on it has the same registry. Nor do its commands hold arguments of a type that NeoForge or one of
  its mods registers, even if a Fabric port on it has the same type.
- Two things can still turn such a client away, neither tried: data that sets NeoForge's environment attributes in a biome or
  dimension type, and NeoForge's data component predicates on an item's `can_break` or `can_place_on`.

## Elsewhere
- NeoForge's console (JLine) is not used on servers.
- The text of the watchdog's message, which shows the stacks of threads as the game prints them.
- The world guard says nothing for worlds played before it existed, or last played on NeoForge itself.

## Libraries
- All jars share one class path, the mods' before the libraries'. A library with its own copy of a class that a mod has too
  sees the mod's, where on NeoForge a plain library keeps its own. The check still counts what the library's own copy of a mixin
  would add.
- The mixins of the libraries that no mod brings are checked without what NeoForge mods add to classes or open, so one that
  needs such a member may be left out.
- Only a mixin config that certainly can't be applied is reported. Doubts about their mixins and code are not.

## Damaged and crafted jars
- A broken library is checked again beside each add-on that has an access transformer, about a second each on the first launch.
- A refused jar that ran out of time costs its 15 seconds again at each launch, and once more for its second chance; up to four times
  where it is slow beside some mods only. A library that no mod brings and that runs out costs them once at each launch.
- The settling is no search for the best set: made-up folders of copies that need one another can lose one that would have fitted.
- Mods of one jar may be lost on account of one another: a jar that is out is tried again only as a whole.
- Two jars that need each other's classes without saying so, together with a clash of libraries, may both stay out.
- Several crafted jars together may use up another mod's share of memory. Data in pack overlays isn't counted in the ranking.

## Also so on NeoForge
- mafglib on a 26.2 server and Kambrik on 26.1.2 fail there too.
- A mod can have the client stop at a list of warnings, which ModernFix (26.1.2) and Fantasy's Furniture without its sets do. A click goes
  on, and `showLoadWarnings = false` in `config/neoforge-client.toml` leaves the list out.
- 26.3: ArPhEx uses a kind of config that this NeoForge no longer has, and stops the game.
- 26.4.1: Guard Villagers and TofuCraft Reload use a class of the client's on a server, and stop it. Kotlin Lang Forge stops the game
  because it doesn't know 26.4.1. FancyMenu, which Drippy Loading Screen needs, changes a call in the game's screens that is another one
  since 26.4, and stops the client.
- FastQuit uses Cloth Config on the client (26.3, 26.4.1). There a client without it crashes; here the mod is off with that reason.
- 26.4.1: with FastQuit and Middle Key Ping together the client crashes as it closes, once the world is saved: FastQuit draws one more
  frame, for which a library of the other has no buffers any more.
- On 26.4.1 (beta) a mod that asks for a stencil buffer on the main render target crashes the game.

## Forge on 1.20.1
Starting and mods:
- Data generation and game tests don't run.
- The signatures of jars are not checked: a mod that checks its own sees an unsigned jar.
- A crash report suspects Forge mods by their mixins only, not by their packages. It and the list of mods name the translated
  copy of a jar and not the file in the mods folder.
- Forge's early loading window is left out, as is what the title screen says of Forge, its mods and updates. The game's brand
  doesn't name Forge.
- A mod that asks its own package for its version (`Package.getImplementationVersion`) gets none.
- Fabric API decides how the resources of mods are listed. Forge's `showAsResourcePack` has no effect.

Registries and data:
- A mod that replaces an entry of one of the game's own registries is refused, with a message that names the entry.
- A point of interest that a mod puts into the game's registry without Forge or Fabric API gets no block states.
- A world from Forge lists client-only mods too. One that isn't installed here gives the warning although nothing would be lost.
- A copy of a block's settings by Fabric API (`FabricBlockSettings.copyOf`) doesn't take the drops that `dropsLike` named from a
  block that was registered only later.

Blocks, items and entities:
- Hoppers and droppers use a block's own container before its item handler, so a handler that filters is passed by there.
- To a Forge mod, a Fabric mod's container that differs by side has no sides.
- `getBedOrientation` keeps the game's null where Forge answers up.
- A food that a Forge mod gives an effect as a supplier holds the supplier in the game's own list. `getEffects` asks it, but a
  Fabric mod that reads the list's field finds the supplier there.
- What a Fabric mod's registry says of tilling a block is done by hoes, and by tools that use the game's hoe for it. A Forge
  mod's tool that asks the block itself (`getToolModifiedState`) isn't told of it.
- A Fabric mod that asks Fabric API how long an item burns gets the answer kept since data packs or a config were last read. A
  Forge mod whose answer changes with something else, such as the state of a world, is asked again only then.
- A fluid of a Forge mod doesn't count for a Fabric mod's fluid tag that lists it: entities are in it by its type only.

On the screen:
- Fabric API places the creative tabs on their pages. A tab's wish to stand before or after another isn't followed.
- With Sodium, a Forge mod's model in the world is drawn in one layer and without its model data, stages of drawing the level
  may be missing, and neither a fluid's opacity nor a block's own choice of the fluid's overlay counts.
- A Forge model in a Fabric mod's wrapper that draws through Fabric's renderer gets no model data there, and its block is
  drawn in one layer in all its states: the last that the first such model names, if that isn't solid.
- Where a Forge model in a Fabric mod's wrapper picks another model for a view or a pass of an item, that one is drawn
  without what the wrapper adds.
- A block that a mod gives no render layer is still drawn by Sodium, and where its model draws through Fabric's renderer.
- A fluid tagged as lava shows no overlay, as the game skips it there.
- What mods add to the debug text shows only while the debug screen is open.
- Cancelling the overlay of the FPS graph does nothing, and cancelling that of the debug text hides the graph too.
- With a mount, the game draws the air above the mount's hearts and Forge below them: a bar that a mod draws between those
  two overlays may cover one of them.
- With a Forge mod loaded, `KeyMapping.set` and `click` reach only the keys whose context is active, as on Forge, so that
  with a screen open they press none of the game's controls. `setDown` on a control does.

Networking:
- A client on Forge itself can't join a server with Fabricated-FML, nor a client with it a server on Forge. Both are refused as
  they log in.
- Players without Forge get none of the attributes and command arguments of Forge and its mods, no tags of the registries that
  these made, and none of Forge's own entries in tags and in Fabric API's list of registries, where the argument types of
  Forge's mods are left out too.
- Of the potions only the numbers of the game's and of Forge mods' are synced. A Fabric mod's potion that a Forge mod
  sends by number is misread where the potions of the two sides' Fabric mods differ.
- A client that lacks a recipe serializer of the server's isn't turned away by name as it logs in: it fails as it reads the
  recipes.
