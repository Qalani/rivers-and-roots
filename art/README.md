# Heron model and animation source

The heron is a grey heron (*Ardea cinerea*). Its model, rig, animation and
texture were made for Rivers and Roots and are covered by the project's MIT
license. The rig follows the bird's anatomy: the trunk turns about the hip
line, the neck bends at its root low in the breast and again at the crook of
the S, and each leg runs from the hip through the shin to the hock, then down
the tarsus to the toes.

## Design

The heron's shape lives in `heron.bbmodel`, a Blockbench Generic Model, and is
edited there. It has 115 cuboids: layered covert and primary feathers on each
wing, breast plumes, a swept crest, a three-part tapering bill, and toes with a
hind toe. Ten empty, unrotated joints carry the animation: `stance` (the root,
on the ground under the hip line), `trunk` (which turns about the hip line),
`rump` (the root of the tail), `shoulder_left`/`shoulder_right`, a two-joint neck
(`neck_root` low in the breast and `neck_kink` at the crook of the S), `atlas`
(where the neck meets the back of the cranium) and `hip_left`/`hip_right`. The
shapes hang from them and carry the rest pose: each wing splits at the wrist into
`inner_wing_*` and `outer_wing_*` so the hands can flex, and each leg is a
zig-zag of `shin_*`, `tarsus_*`, `toes_*` and `hind_toe_*`.

`heron_design.py` reads the file, converts it to Minecraft model space, gives
every cuboid a whole-pixel box-UV layout and paints an original 128×64 texture
texel by texel from what each cuboid is: white head and neck with a dotted dark
streak down the foreneck, a yellow eye with the black stripe sweeping back to a
black-sided crest, black shoulder patches, grey mantle and coverts, slate and
black primaries, a yellow bill and yellow-brown legs. The UVs are regenerated
every run, but the texture you paint in Blockbench is kept: each cuboid whose
whole-pixel size is unchanged keeps its texels, moved to its new place in the
layout. Only new or resized cuboids are painted by the script; run
`python3 art/heron_design.py --repaint` to discard hand painting and repaint all.
Fractional cuboid sizes keep whole-pixel UVs: the Java model uses a negative
`Dilation`, and the `.bbmodel` gets explicit per-face UVs, so Minecraft and
Blockbench sample exactly the same texels.

## Editing and regeneration

Open `heron.bbmodel` in Blockbench to edit the shape or to play the **20
animation clips**. Clips play with the adult rendering scale and the animation
controls. Edit shapes and bones freely; keep the control bone names, and keep
cuboids unrotated (rotate their bone instead). Then, with Python 3, Pillow and
NumPy installed, run these from the project root:

```sh
python3 art/heron_design.py
python3 art/generate_heron.py
```

`generate_heron.py` defines the animation curves. It writes the Java model and
pose calculator, the previews, `src/test/resources/.../heron-pose-samples.json`,
and the texture, UVs, eyelids and clips back into `heron.bbmodel` (your bones,
cuboids and paint are left as they are). The clips in the `.bbmodel` are a view of
those curves: keyframes edited in Blockbench are overwritten on the next run, so
make animation changes in `generate_heron.py`. Joint lengths, rest angles, eyelid sizes and the
fish-holding point are taken from the model, so the Java pose calculator and
foot-planting solver follow any change to the legs or wings. Two tests guard
the result: `HeronAnimationParityTest` requires the Java runtime to reproduce the
generator's poses, and `HeronAnimationTest` repeats the leg geometry in its
independent foot kinematics (update those constants if you change the legs).

Clip rotations use Blockbench's own convention: keyframes add to a bone's rest
rotation in the same frame, so pitch and yaw are negated from Minecraft's, as
the rest rotations are (Blockbench 5.2 `BoneAnimator.displayRotation`). A copy
of the file whose pitch keyframes had been flipped played the strike upward and
the wade backward; regenerate the file rather than editing clip keyframes.

It regenerates the Blockbench project, texture copies, model previews, runtime
mesh and pure Java pose calculator. `heron_model.java.in` and
`heron_animation.java.in` provide the Java templates. Reflect edits in those
source definitions before regeneration; generated files will be overwritten.
Use `python3 art/generate_heron.py --previews-only` to refresh the artwork without
rewriting Java, texture copies or the Blockbench project.

The clips are:

- `calm_idle`, `slow_wade`, `preen`, `wing_stretch`, `feather_shake`
- `scan`, `strike`, `recover_from_strike`, `recover_from_scan`, `fishing_sequence`
- `takeoff`, `flight_and_glide`, `landing`
- `one_leg_rest`, `sleep`, `storm_shelter`
- `feed_chick`, `build_nest`

Reference clips are sampled at 20 Hz. The runtime evaluates the smooth curves
at render time and blends in each bird's attention, blinking and movement.
The original phase IDs 0–6 and fishing timings remain compatible with 1.1.0
and 1.2.0. New phases 7–14 cover flight, rest, weather and nesting.

Flight retracts the neck into an S, spreads the wings, alternates broad wing
strokes with a stable glide, and trails the legs with the toes closed along the
shanks. Takeoff and landing meet the flight pose continuously.

- **Takeoff** (one second) uses a phase-locked six-tick power stroke, delivering
  three clear downstrokes even when the independent cruise clock is gliding. A
  three-tick planted crouch precedes real ascent. On push-off the neck stretches
  forward with the bill level and the legs hang below the bird, toes drooping;
  the body tilts forward in two stages as it climbs; only in the second half do
  the legs swing back to trail and the neck fold into the S.
- **Landing** (one second) is front-loaded around touchdown at its midpoint: the
  body flares up past its standing angle, the neck stretches towards the landing
  spot, the tail spreads down as a brake and the legs swing forward to meet the
  ground, under quick braking strokes that start and end with the wings raised.
  From touchdown the feet stand on the ground, the legs give under the bird's
  weight, and the raised wings fold. `HeronEntity` brakes the final descent to
  match: it slows from cruising speed over the last block or so and its last step
  ends exactly on the landing point, so the bird touches down as the legs arrive
  (ticks 9–11 in simulation) instead of stopping in the air above it.

Rest folds one leg at the hock, with the toes curled under the tucked foot,
while the other foot stays planted. Sleep closes both eyelids and turns the head down; the client
blends waking poses over eight ticks. That last transition uses each rendered
bird's prior pose, so it is a client blend rather than a standalone clip.

The walking cycle bends each leg at the hip and the hock, advances each raised
foot with a clear swing, and counter-rotates the toes and hind toe during the
planted stance. Ground contact follows the full shin/tarsus/toes/hind-toe chain.
Two head hold-and-advance cycles accompany each stride: the neck root moves
fore/aft while the neck kink and the atlas compensate to keep the bill level. The
cycle follows actual limb movement and blends back to idle when the bird stops.

The beak opens during the head toss, parent feeding and nest work. A separate
`HeronFishFeatureRenderer` renders Minecraft's vanilla raw salmon item in the
actual animated beak frame, including all ancestor and juvenile transforms.
The item is visual: it is never dropped or placed in an inventory. Ordinary
catches toss and shrink toward the throat before the server clears them;
parent catches remain visible during travel and pass out of the beak during
the feeding phase. The heron's texture has no fish painted into it.

Chicks use the entity's gradual 0.55-to-1.0 growth scale exactly once. The model
adds a subtly broader torso, shorter neck and larger head, fading smoothly to
the original adult proportions. It does not apply another baby half-scale.

### Sleeping tuck

Asleep, the heron folds its neck back into the shoulder feathers and lays its head
along one flank with the bill pointing back, tucked under that side's wing. The
wing rolls out about 20° and stands slightly off the body to cover it; which side
is chosen per bird. The `SLEEP` constants in `generate_heron.py` were tuned
against the actual cuboids: no head volume inside the wing, about 6% of the head
nestled into the flank where the wing hides it, and nearly all of the head
covered by the wing seen from that side. Settling in is staged so the head never
passes through the wing on the way: the neck folds first, the head turns aside a
little later, and the wing lifts early and briefly higher before settling. The
generator's `validate()` checks the first and last of these with an exact
box-overlap test at every quarter tick of settling in and when asleep.

## Previews and checks

`heron-animation-showcase.gif` demonstrates the behaviour poses in a fixed
camera across 487 sampled poses (repeated held poses may be combined by GIF encoding). `heron-model-preview.png` shows nine representative
adult poses. `heron-growth-preview.png` compares newly hatched, half-grown and
adult proportions at the same camera scale. `heron-wading-preview.gif` isolates
the slow gait. `heron-walk-side-preview.gif` exposes the joint articulation and
head cycle from the side; `heron-walk-contact-sheet.png` shows eight stride
positions. Both are reproduced by the generator's `walking_preview()` helper.
`heron-takeoff-preview.gif` isolates the faster one-second launch at 20 fps; `heron-takeoff-preview.png` shows six actual points on that curve, and `heron-landing-preview.png` six points on the landing (`python3 art/restoration_preview.py` writes all three). None adds fabricated world movement to the model render.

These are textured software renders of the actual model and shared pose curves,
**not Minecraft screenshots**. The renderer in `render_heron.py` uses the model's
texture, vanilla box UVs, alpha cutout and a depth buffer. GIF playback timing
is approximate. The software previews show the heron model; the separate vanilla
salmon item feature, habitat particles, world movement, nest block and journal
screen are not included in those model previews.

The pose regression tests (`HeronAnimationTest`) cover fishing and flight boundaries, return to idle,
large per-bird seeds, visible motion, stable gliding, eyelid closure, the bent
shin/tarsus/toes/hind-toe contact chain, continuous folding at the hock without
ground penetration, readable nest/feeding gestures, and long-running rest poses. The new checks also require three pronounced takeoff downstrokes, a planted anticipation pose and delayed leg tuck,
a stretched neck with a level bill and hanging legs while climbing, landing legs
that reach forward before touchdown and stand on the ground from it, braking
strokes before touchdown, and closed toes in flight. The flight game test checks
that the bird really touches down in the middle of the landing animation.
For the grey heron, `HeronAnimationTest`'s independent leg kinematics agree with
the generated foot-planting solver that planted feet rest exactly on the ground
(model y 24) in every tested pose, and the generator's own checks confirm that
the curves are finite, fishing boundaries are continuous and gestures return to
neutral. Pose renders of every clip were reviewed by eye.

## Restoration workstation and materials

`restoration_assets.py` creates original 16×16 textures, block models, loot and
recipes for the River Survey Table, Riffle Gravel and Brushwood Bundle. The table
is a wooden/reed field desk with a blue-green survey sheet and compass motif.
The gravel is a stable, plantable bed material; tied brushwood is passable cover
that can retain source water. Shared localization/tag entries are emitted to a
merge fragment rather than replacing other content.

`restoration_preview.py` renders `restoration-content-preview.png` from those
actual block models and textures. It does not mock the live in-game survey camera.
The camera view itself is implemented by the client and renders the actual world.


## Riverkeeper equipment icons

`riverkeeper_equipment_assets.py` draws three original 16×16 transparent inventory
icons and their item models: Riverkeeper Hood, Riverkeeper Coat and Riverkeeper
Trousers. Their green clothing, tan bindings and small gold details match the
existing Marsh Waders and Riverbed Spade icons. Run it from the project root:

```sh
python3 art/riverkeeper_equipment_assets.py
```

The models and PNG files are written under
`src/main/resources/assets/riversandroots/models/item/` and
`src/main/resources/assets/riversandroots/textures/item/`. Worn clothing uses
Minecraft's leather armor renderer with the set's green dye. Shop Waders retain
the native Depth Strider III enchantment. The complete four-piece worn set
provides Quiet Approach while crouching.

`riverkeeper-equipment-preview.png` and `restoration-rewards-preview.png` show the
actual five equipment icons at nearest-neighbor scale, with their current
functions. They are asset contact sheets, not in-game screenshots. The live
survey camera and tracked world markers render Minecraft's real world.

The older `restoration_reward_assets.py` retains the original spade, wader and
legacy tool icon sources for old-save compatibility. Reed Planter and Watershed
Staff are now inert retired items exchanged for Marks at the table. They are not
new functional rewards. If rebuilding those historical icons, run the current
Riverkeeper generator afterward to restore the active preview and merge data.

These reward assets are original code-native pixel art under the project's MIT
license. Exact
functions, prices and migration rules are in `../docs/RESTORATION_REWARDS.md`;
release verification is recorded separately in `../VALIDATION.md`.

## Riverkeeper building collection

`riverkeeper_building_assets.py` creates the 1.21.0 building collection from
named native Minecraft cuboids. Its materials reuse the project's original
weathered and wet fishery timber, rope, aged copper, patinated copper, woven
reeds, thatch, wicker and rushes. The lamp's warm core and the basket soil refer
to vanilla texture resources; no vanilla pixels are embedded in the mod.

```sh
python3 art/riverkeeper_building_assets.py
python3 art/validate_riverkeeper_buildings.py
```

The generator writes the straight boardwalk, L-joined corner and four-tread
steps, the complete three-block footbridge, the 3 × 3 viewing hide, the planted
habitat basket, standing/hanging lanterns and marker sign resources. It also
writes their crafting recipes, recipe-book unlocks, loot and English item
names/tooltips. `riverkeeper_buildings/` holds the named editable assembly
sources, palette/provenance, exact physical part offsets and validation receipt.
Those native JSON meshes can be opened in Blockbench. Use the generator for
edits so regeneration preserves the runtime/source agreement.

Every opaque axis-aligned face is clipped against the complete solid union
before export. This removes internal faces and overlapping coplanar surfaces.
The footbridge is then split into its six actual owner cells: three decks and
three upper rail cells. The hide is split into 32 real cells: nine floor pieces,
seven pieces on each wall level and nine roof pieces. No world mesh extends
outside its owning block. Its doorway and centre interior remain actual air
on both wall levels. The roof follows the same 24-course stepped profile as the
production collision geometry, keeping two blocks of headroom over the deck.
Bridge and hide inventory models show scaled complete assemblies.

The marker sign uses Minecraft's real standing/wall sign model, editable sign
text and vanilla sign block entity. Its 64 × 32 entity atlas is an original UV
arrangement of the existing fishery timber, rope and patina pixels. It is not a
painted imitation of a sign interface. The static item mesh is intentionally a
separate, small board-and-post inventory model.

`validate_riverkeeper_buildings.py` checks exported owner-cell bounds, UV
ranges, declared texture files and overlapping coplanar faces. It compares the
entire exposed bridge/hide surface area with the sum of their exported real
parts, catching faces that would be lost or repeated at part boundaries.
Native Minecraft baking, four-facing collision passages, sign rendering-path
selection and gameplay placement/destruction are verified separately in the
release validation evidence.

`riverkeeper_pennant_assets.py` owns the dyeable boat pennant's five independently
posed pieces and full inventory model. It uses existing project materials and
vanilla white wool/sandstone references. Only the cloth carries tint index 0;
the embroidered fish, timber mast and patinated finial retain their colours.
The client renderer controls flutter without adding a world simulation tick.

The release's native collection previews project captured Minecraft-baked
vertices and exact resource pixels using a depth-buffered software renderer.
The marker board/post capture comes from the actual vanilla `SignModel`; the
footbridge and hide use their production part offsets. These images are asset
and assembly reviews, not graphical game screenshots or shader tests.

## 1.26 transport network models

`transport_network_assets.py` defines the Transport Skiff, its paddle wheels,
the chart-top Transport Hub, three physical landing attachments and eight
tiered module icons. These are native Minecraft JSON models built from named
cuboids. The exposed-union clipping helpers remove internal and overlapping
coplanar faces before export. The generator also writes their recipes,
recipe-book unlocks, blockstates, item parents, loot, axe tags and language
entries. It retires the old waybill recipe/unlock while retaining its saved-item
model. If regenerating the older base delivery assets too, run
`river_delivery_assets.py` before `transport_network_assets.py`.

The transport palette references installed Minecraft dark oak, warped planks,
cut copper, barrel materials and tier metals, together with the existing mod
rope texture. It creates no raster textures and does not embed vanilla texture
pixels. The fishing hull retains its existing reed/weathered timber palette.
Transport body scale is 0.75, compared with the fishing body's 0.60; both use
the original 0.60 worker scale and original animated handover coordinates.
The wider transport wheels and hull span approximately 0.894 world blocks,
inside its 0.90-block physical width. Its separate stern cleat and relocated
pennant clear the storage and jib crane.

The Range Tower has four small copper/teal turrets and a roof underside at
14 model pixels in its upper block, leaving the centre/front worker bay clear.
The Cargo Store mounts immediately behind the landing, and the Loading Crane
mounts above that store with its hanging hook above the walking bay. The
Transport Hub has a broad flat chart surface, river markings and a compass.
Speed icons use a propeller motif; Capacity icons use a strapped crate. Tier
metals and one through four raised pips distinguish I–IV in both families.

Run from the project root with Python 3; the preview additionally needs Pillow:

```sh
python3 art/transport_network_assets.py
python3 art/transport_network_preview.py
```

The asset audit requires cached Minecraft 1.21.1 client resources. In this
development workspace it locates them under the sibling `tooling/gradle-home`
directory; another checkout must provide that cache or adjust the lookup.
`transport_network/resource-audit.json` records the 15 exported models' bounds,
UV validity, resolved materials and file hashes. `provenance.json` records
material references and renderer dimensions. Named pre-clipping geometry is
also saved as `*-editable.json`; the Python generator is the maintained source.

`transport_network/model-geometry-preview.png` is an orthographic geometry
inspection with deliberately simplified material colours. The two boats are
shown at the same world scale with the same-sized operator. This preview is
**not an in-game screenshot**, native render capture, shader check or animation
test. See `../VALIDATION.md` for the separate checks actually executed for the
release.
