# Familiar crews and water voles — 1.22.0

This update runs on **Minecraft Java 1.21.1 with Fabric and Java 21**. The mod version is 1.22.0; the Minecraft version remains 1.21.1.

## Meet your crew

Each fishery skiff operator and dockhand receives an individual identity. The nickname, personality, accent colour and outfit detail are saved with the actual entity and synchronized to clients. Workers from older saves receive stable defaults based on their existing identity, so loading an older save repeatedly does not reroll their character.

| Personality | Tendencies | Visual clues |
| --- | --- | --- |
| Shy greeter | More nods and hat tips, less frequent social approaches | Folded neckerchief and soft hat ribbon |
| Show-off | More cheers and catch displays | Reed feather, bow and copper knot |
| Grumbler | More mock arguments and shrugs | Mended apron, pocket stitching and hat patch |
| Storyteller | More conversations and friendly greetings | Scarf, hat token and reed sprig |

Every personality can use several gestures. Chance, context, partner and reply variation keep encounters varied. A worker with no catch does not display an imaginary fish. Gestures and conversations end, and the existing physical fish handover and unloading routine continue.

There are 48 default nickname choices, six earthy accent colours and four small pin variations. Different workers can naturally share a nickname. Names are not global identifiers; the entity's saved identity is authoritative.

### Controls

- **Sneak-right-click a boat or dockhand with an empty hand:** inspect the worker's nickname and personality.
- **Ordinary right-click a boat:** open its nine-slot cargo inventory.
- **Ordinary right-click a carrying dockhand:** retrieve the held catch.
- **Sneak-use a plank on a boat:** repair the hull as before.
- **Use a pennant or shears on a boat:** attach or recover its pennant.

Name tags and other existing custom entity names take precedence in the entity's display name. The personality and generated nickname remain saved beneath that custom label. Small outfit accessories follow the head and torso during waves, bumps and handovers.

## Make room for water voles

Voles are small passive riverbank animals with eight health and three brown coat variants. They scurry between nearby patches, stop to peek, shelter in vegetation or a burrow, carry food, sit upright to nibble, and make short surface swims. Nearby rushing players can startle them. Damage interrupts hiding or eating and starts an escape response. Crouching, quiet-approach equipment and a viewing hide help with observation.

### A living covered bank

The habitat rule checks actual blocks. A suitable patch contains at least **four distinct vegetation blocks linked by traversable bank cells** beside freshwater. Each cell needs a dry, traversable space over natural supporting ground, cover at or immediately beside it, and nearby surface water. Small changes in bank height are supported where there is headroom.

Useful cover includes short and tall grass, ferns, sugar cane, leaves, reed beds, rushes, marsh iris and planted Riverkeeper Habitat Baskets. A solid basket can shelter the walkable cell alongside it. Keep a continuous route between the plants and water; a collection of isolated decorative pieces may leave gaps in the corridor.

This uses the same real planting you already do for planted-margin restoration tasks. Planting the bank can therefore earn existing task rewards and also create habitat for a visible new resident. No additional Marks purchase is required to make a bank eligible.

Voles are registered in river, swamp and mangrove swamp spawning. The existing bounded wildlife pulse can also bring one to a suitable assessed bank in an older world. Arrival is gradual and probabilistic, depends on loaded terrain, and respects `doMobSpawning`. The supplemental pulse also uses the existing `thrivingWildlifeEnabled` setting. In a loaded world, natural arrivals stop when the local neighbourhood already contains six living voles by default; this check covers 32 blocks horizontally and eight vertically. Spawn eggs and commands remain available for deliberate placement.

### Food and nibbling

Voles can pick up **one** nearby dropped wheat, wheat seeds, short/tall grass, fern, sugar cane, reed bed or rush item. They carry it visibly, seek a dry sheltered place, sit upright and eat with moving paws, chewing, crumbs and quiet eating sounds. Right-click with suitable food to offer one directly.

They can also take a small visible clipping from suitable bank vegetation. This cosmetic blade leaves the planted block intact and cannot be recovered as a newly created item. Actual picked-up or hand-fed food is saved while carried and returned once if the vole dies before eating it. Unfinished routines have bounded retries, so a blocked meal destination does not leave the animal permanently idle.

Automatic pickup and plant clipping respect `mobGriefing`; deliberate hand feeding remains available. The food and cover lists are ordinary data-pack tags under `riversandroots:water_vole_food`, `water_vole_cover` and `water_vole_forage`.

## Water Vole Burrow

The burrow is a small hollow bank shelter with an actual entrance, interior and collision shape. Place it on a solid supported bank, with the entrance pointing towards dry accessible ground. A vole can enter from that doorway and peek or rest inside. Keep vegetation and freshwater nearby to support a living patch.

### Crafting

Use a crafting table. These rows may occupy either side of the grid:

| Row | Left ingredient | Right ingredient |
| --- | --- | --- |
| Top | Reed Bed | Reed Bed |
| Middle | Stick | Stick |
| Bottom | Dirt | Dirt |

**Output: one Water Vole Burrow.** Both the shelter and a Water Vole Spawn Egg are in the Rivers and Roots Creative tab.

The shelter can be waterlogged and preserves its source water when removed. Voles use a dry shelter; drain a flooded entrance or choose a higher bank. The block has no ticking inventory or occupant storage, and the animal stays a real entity while sheltering.

Occasional natural burrows appear in suitable newly generated river and swamp banks. Generation places at most one on an eligible chunk attempt, checks covered habitat and a dry entrance, stays within its owning chunk and skips structure-protected chunks. In an existing explored bank, place the craftable shelter yourself. Animals do not excavate player construction to create one.

## Field notes and tuning

Carry a Field Journal or use a survey staff near the new residents. The journal records discoveries for water voles, their foraging, burrows and the fishery crews, alongside earlier discoveries and restoration records.

The existing `config/riversandroots.json` accepts:

```json
{
  "waterVolesEnabled": true,
  "waterVoleLocalPopulationCap": 6,
  "aiPathfindingBudgetPerWorldTick": 16
}
```

These are example fields to merge into the existing configuration, not a replacement for every setting. Restart the world/server after editing. The population limit is clamped to 0–12; zero prevents natural vole additions. The enabled setting controls natural vole arrivals and new-chunk burrow decoration. Existing configuration files use the new defaults when these fields are absent.

Voles share the existing per-world pathfinding budget with the other animals. Their decisions are staggered, habitat searches are bounded, valid routes are reused, and failed destinations have a brief, bounded memory invalidated by local terrain changes. Vole habitat itself is read live rather than retained in a cross-world cache. Optional existing diagnostics include vole habitat-scan and path-request counts and path timing. Movement, reaction and animation continue normally between decisions.

See [release validation](../VALIDATION.md) for the tested behaviour and compatibility. The release includes original editable asset-generation sources for the new coats, burrow and crew accessories.
