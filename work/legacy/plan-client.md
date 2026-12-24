# Legacy backend, the client (Forge 47.4.32, Fabric API 0.92.13)

Design only. Nothing was built or run. Counts are jars out of the 50 pinned mods, by class references (they include Connector and
Forgified Fabric API). Names are Mojang's. "Twin" is the class in `neoforge/src` that ours follows.

## 1. What the generators give
- About 170 client classes get hooks. Screens, input, tooltips, fog, camera, FOV, items in hand, armor, particle code, model loading,
  geometry JSON, sprites, shaders, entity renderers and `Minecraft.<init>` come in Forge's form.
- All client members the member step leaves out come back as added methods in hooks, except `Options.load(Z)`.
- Hooks load by need. So each row below that relies on an added method needs it in its seam's triggers or `needs.json`.
- Kept the game's by `forge/hooks.rules` for Fabric: `GameRenderer.render`, `LevelRenderer.renderLevel`, `RebuildTask.compile`,
  `LiquidBlockRenderer.tesselate`, `SoundEngine.play`, `ModelBakerImpl.bake(2)`, `SheetedDecalTextureGenerator.endVertex`.
- Ten retyped fields get a second field of the same name. Forge's code fills the new one, the game and Fabric API the old one.

## 2. Five rules of this area
1. **One store.** Where Forge retyped a table that Fabric API writes, there is one table. Never two that drift apart.
2. **The game draws, Forge listens**, where Fabric mods mix into the drawing (HUD, level, chunk). Same as on 26.x.
3. A Forge feature Fabric API also has goes through Fabric's API (fluid drawing).
4. Each seam is one package, one mixin config, one `seams.json` entry, one coverage row, one test.
5. Our client mixins that a renderer mod may overwrite are checked at launch. If they cannot apply, the player is told.

## 3. Retyped and doubled tables
| Table | Fabric API 0.92.13 | Choice | Twin |
|---|---|---|---|
| Particle providers: int map / name map | accessor writes the int map | keep `ParticleEngine.<init>` and `register` the game's. Show Forge's name map through the game's field. Without this Fabric particles vanish | `ParticleResourcesMixin`, `ProvidersByNumber` |
| Block and item colors | `BlockColorsMixin.get` reads the game's `IdMapper` | keep `<init>`, `register`, `getColor` the game's (rules only). `createDefault` hook still posts Forge's event | none needed |
| `KeyMapping.MAP` | accessor reads names and keys, not `MAP` | keep `<clinit>`, `<init>`, `set`, `click`, `resetMapping` the game's. Fill Forge's lookup beside | `KeyMappingLookupMixin` |
| Block and fluid layers: `TYPE_BY_*` / `BLOCK_RENDER_TYPES` | `BlockRenderLayerMap` writes `TYPE_BY_*` | keep `getRenderLayer(FluidState)` the game's. Forge's `setRenderLayer` also writes `TYPE_BY_*`. `getRenderLayers(state)` answers a multi-layer set Forge set, else the game's answer (cached per type) | new |
| Dimension effects: vanilla map / Forge manager | accessor writes the vanilla map | keep `forType` the game's. At the end of `DimensionSpecialEffectsManager.init` copy the manager's effects into the vanilla map | new |
| Creative tab pages | moves and pages tabs itself | keep the screen's `init`, mouse, tab position and drawing methods the game's | the creative tab rules of `neoforge/hooks.rules` |

## 4. HUD (ForgeGui 14, overlay events 12)
Forge's `Minecraft.<init>` hook makes `new ForgeGui`. `ForgeGui.render` replaces all of `Gui.render`, so Fabric mods' `Gui`
mixins and `HudRenderCallback` would be dead.

**Choice.** Keep `ForgeGui` as published and as `Minecraft.gui` (casts and `IGuiOverlay` need it). One mixin of ours, always on, makes
`ForgeGui.render` run `super.render` (the game's HUD) instead. A second mixin on `Gui` (seam `hud`) draws Forge's overlay list around
the game's elements, as `HudMixin` and `HudLayers` do on 26.x.

| Part of the game's HUD | How |
|---|---|
| Calls (vignette, spyglass, helmet, frostbite, portal, hotbar, crosshair, boss bar, vehicle, jump, XP, item name, demo, effects, debug, subtitles, scoreboard, chat, tab list) | `@WrapOperation`: Pre event, original, Post event |
| Inline code (armor, food, air, sleep, record text, title) | `@WrapWithCondition` on their draw calls, sliced by the profiler names; a cancelled Pre skips them |
| Mods' overlays | drawn before the element they precede in `GuiOverlayManager.getOverlays()` |
| `leftHeight`, `rightHeight` (read by 7 mods) | counted around the bars, as on 26.x |
| Forge-only work inside `ForgeGui` | ours: helmet overlay of `IClientItemExtensions`, air for Forge fluid types, `CustomizeGuiOverlayEvent.DebugText` and `.Chat` |

Cost: `ForgeGui.renderHealth/renderArmor/renderHUDText` are not called. Quark mixes into `renderArmor`, Gnetum into `render`; both
then do nothing there. Oculus injects at the head of `ForgeGui.render` and must still run (spike 1). The mixins apply, as the methods stay.
**Rejected.** ForgeGui draws and we call Fabric's callback: Fabric mods' `Gui` mixins stay dead. Dropping `ForgeGui.render` with a
runtime rule: Oculus's required mixin would fail. Two modes picked by the installed Fabric mods: two paths to test.

## 5. Level, chunks, fluids
| Feature | Fabric API in the method | Choice |
|---|---|---|
| `RenderLevelStageEvent` sky, entities, block entities, particles, weather (13) | `WorldRendererMixin` | `@Inject` in `renderLevel`. Block-layer stages and `AFTER_LEVEL` already come from hooks |
| Highlight event, block entity render boxes, breaking overlay with `ModelData`, mipmap blur | same | wrap `renderHitOutline`, the two block entity `render` calls, `renderBreakingBlock` |
| Screen layers, `ScreenEvent.Render`, GUI far plane (17) | screen API at `renderWithTooltip` | wrap that call to `ForgeHooksClient.drawScreen`; modify the two depth constants |
| `ModelData` 17, model render types, `render_type` JSON, `setRenderLayer` 11 | Indigo redirects `renderBatched` in `compile` | see below |
| Custom fluids (FluidType 19, client extensions 11) | `FluidRendererMixin` | register one Fabric `FluidRenderHandler` per Forge fluid: sprites and tint from `IClientFluidTypeExtensions`. No change to `tesselate`. Tint alpha needs a mixin on the private `vertex` |
| Fog, camera angles, FOV | none | hooks, as published |

**Chunk seam.** `@ModifyExpressionValue` on `getRenderShape()` in `compile`, with `@Local` sugar. For a model that is a vanilla
adapter in Fabric's sense and uses Forge's methods: take `ModelData` from the task (`ChunkCompileTask.getModelData`, added and
filled by the hooks), pass it through the model's `getModelData`, loop over `getRenderTypes`, begin each buffer, call Forge's `renderBatched` with data and type, return
`INVISIBLE`. Other models go on to Indigo untouched. "Uses Forge's methods" is a `ClassValue` per model class (overrides of
`getRenderTypes`, 5-argument `getQuads`, `getModelData`, AO; a `render_type` group; a multi-layer block). No allocation per block
beyond Forge's own. Twin: `SectionCompilerMixin`, `SectionHooks`.
**Rejected.** A Fabric `BakedModel` adapter that overrides `isVanillaAdapter`: Indigo asks the same for items and would skip
Forge's item passes. Wrapping baked models: mods test `instanceof`. Forge's `compile`: Indigo's redirect loses its target.
**Limit.** Sodium replaces `compile`; Forge models then draw one default layer without data. Report it; solve in Phase 5 (spike 3).

## 6. Models, items, entities
| Area | Who does it | Fabric API | Ours |
|---|---|---|---|
| `ModelEvent` 14, extra models, geometry loaders 6, composite and fluid container models | hooks in `ModelBakery`, `ModelManager`, `BlockModel`, `FaceBakery` | model loading API | nothing but triggers |
| `baker.bake(loc, state, sprites)` (added) | bypasses Fabric's model modifiers | on the 2-argument method | `@Inject` HEAD: with the default sprite getter, call the 2-argument one |
| Item rendering, passes, `BlockEntityWithoutLevelRenderer` 22, custom font, arm poses, armor models | hooks in `ItemRenderer`, `ItemInHandRenderer`, `HumanoidArmorLayer`, models | Indigo and `ArmorRenderer` inject in hooked methods that pass the build check | none |
| Entity, block entity renderers, layers, skins | `EntityRenderersEvent` from lifecycle and hooks | injects in renderer factories | none |
| Shaders 9, stencil 2, sprites, atlases, custom sprite loaders, mipmaps | hooks and members | `ShaderProgramMixin` in `ShaderInstance` | none; check in hookCheck |
| Color events 13, particle events 13 | hooks post them | section 3 | section 3 |
| Reload listeners 8 | `initClientHooks` registers them | resource loader | none; order checked by test |

## 7. Screens, input, sound
| Area | State | Ours |
|---|---|---|
| Screen init, open, close, containers, toasts, potion size | hooks; `ScreenMixin` of Fabric passes | none |
| Screen mouse and key events | inside lambdas of hooked `KeyboardHandler`, `MouseHandler`; Fabric injects in the same lambdas | prove with spike 2 |
| Tooltips (events 5, factories 8, item tooltip 15) | hooks in `GuiGraphics`, `ClientTooltipComponent`, `ItemStack` | none |
| Key mappings 18, contexts 14 | members, section 3 | port mixin; `by-hand.txt`: `Options.load(boolean)`, which `ClientModLoader` calls |
| `InputEvent` 14, movement input 4 | hooks in `Minecraft`, `MouseHandler`, `KeyboardHandler`, `LocalPlayer` | none |
| Sound events, mods' own streams (1) | `play` is the game's; Fabric redirects `getStream` | port `SoundEngineMixin` almost as is |
| Custom particle render types | `ParticleEngine.<init>` kept the game's (section 3) | the same mixin sets Forge's ordered map at its end |
| Title screen | Forge writes brand lines in `render` | keep `TitleScreen.render` the game's; the Mods button stays (hook) |
| Mod list and config screens 7 | published classes | none |

## 8. Files (all under `forge/`, Java in `src/runtime/java/io/github/cmdralph/fabricatedfml/forge/`)
| File | Purpose | Follows | Lines |
|---|---|---|---|
| `HudOverlays.java` | overlay list around the game's HUD | `HudLayers` | 230 |
| `mixin/hud/GuiMixin.java` | wraps the elements | `HudMixin` | 350 |
| `mixin/hud/ForgeGuiMixin.java`, `DebugTextMixin.java` | hand over to the game; debug and chat events | new | 90 |
| `mixin/screen/GameRendererMixin.java` | layers, render events | `mixin/screen` | 70 |
| `mixin/level/LevelRendererMixin.java` | stages, highlight, render boxes, breaking data | `LevelRendererMixin` | 160 |
| `mixin/sections/ChunkCompileMixin.java`, `ForgeModels.java` | Forge models in chunks | `SectionCompilerMixin` | 180 |
| `FluidHandlers.java`, `mixin/fluiddrawing/VertexAlphaMixin.java` | fluids through Fabric | `fluiddrawing` | 110 |
| `mixin/rendertypes/ItemBlockRenderTypesMixin.java` | one layer table | new | 80 |
| `ProvidersByNumber.java`, `mixin/particles/ParticleEngineMixin.java` | one provider table | same names | 170 |
| `mixin/input/KeyMapping*.java`, `OptionsMixin.java` | lookup, limited load | `KeyMappingLookupMixin` | 150 |
| `mixin/sound/SoundEngineMixin.java` | sound events | same name | 100 |
| `mixin/models/ModelBakerMixin.java`, `mixin/dimension/EffectsMixin.java` | two small joins | new | 60 |
| `hooks.rules`, `by-hand.txt`, `seams.json`, mixin configs; `testmods` client parts | rules, triggers, tests | NeoForge's | 250 |

Seams: `hud`, `screen`, `level-stages`, `sections`, `fluids`, `particles`, `input`, `sound`. Always on: the `ForgeGui` hand-over and the
one-store joins (a Forge mod must not be needed to keep Fabric mods right). `level-stages` triggers on the event classes and
`getRenderBoundingBox` overrides.

## 9. Order, and what proves each step
| # | Step | Done when |
|---|---|---|
| 1 | Rules of sections 3, 7; recipes and `hookCheck` run on 1.20.1 | build passes; no Fabric injector without target or left in a dead method |
| 2 | One-store joins | game client: a Forge and a Fabric test mod each show a particle, a block tint, a cutout block, a key |
| 3 | Models and items (hooks only) | screenshot: custom loader block, `render_type` block, BEWLR item |
| 4 | Sections and fluids | screenshot: model that changes with `ModelData`; a tinted fluid; same pack with a Fabric FRAPI block |
| 5 | HUD | screenshot and log: a mod overlay, a cancelled food bar, `HudRenderCallback` text, both shown |
| 6 | Level stages, screens, sound, input | log check for each event; a cancelled sound is silent |
| 7 | Corpus client runs with Fabric API, then Sodium | each client mod has one check of what it does |

Unit tests: `HudOverlays` order and cancel, `ProvidersByNumber`, `ForgeModels` detection, each with its failing case.

## 10. Spikes, before writing the code
1. Oculus's head inject on `ForgeGui.render` beside our hand-over: which runs first, and does HUD hiding still work?
2. Do hooked lambdas keep the game's names, so both Fabric's screen handlers and Forge's events run?
3. Sodium + Indium: can one adapter give Forge models their data there without changing item drawing?
4. Does `super.render` from a mixin in `ForgeGui` link at runtime with Intermediary names?
5. Does `tesselate` of the game draw a Fabric-registered Forge fluid with flow, overlay and layer as Forge does?

## 11. Risks
- Forge mods' mixins into the seven kept methods were made for Forge's form (`renderLevel` 4+ mods). `MovedPoints` helps only some.
- Forge's hooked `renderBatched` may skip the `tesselateBlock` overload Indigo injects into (FRAPI models in pistons).
- A mod reading a retyped Forge field through its access transformer finds it empty (colors).
- Inline HUD slicing breaks silently if a Fabric mod redirects the same draw calls; the launch check must say so.

## 12. Expected of other areas
- **Build:** recipes, members and `hooks.json` for 1.20.1; class tweakers for the fields our mixins shadow; `forge` mixin configs at
  level `JAVA_17`; `drawScreen`, `GuiOverlayManager` and the event classes renamed to Intermediary in the runtime jar.
- **Loader:** `ClientModLoader` run from the `Minecraft.<init>` hook; `ImmediateWindowHandler.loadingOverlay` returning the game's
  overlay; no version check over the network.
- **Registries:** vanilla registries stay, so raw ids and `ForgeRegistries` delegates work; tab events and order.
- **Needs/common:** `Item`, `Block`, `FluidType`, `MobEffect` initialise their client extensions; `requestModelDataUpdate` and
  `ModelDataManager` on `Level`; fluid types for entities.
- **Network:** login, respawn and custom payload hooks in `ClientPacketListener`; server list data.

## Unverified
- No game, Gradle or mixin application. Injection points come from patches and `javap`, not from a run.
- That Fabric's handler colour carries no alpha in drawing, and that Sodium reads the same fluid registry.
- How Sodium replaces `compile` and `LevelRenderer`.
- Fabric creative tab placement of Forge tabs. Gnetum, Oculus and Quark behaviour beyond their annotations.
- Mods' mixins into the kept methods were counted by class and method name only, not by injection point.
