# White-tailed eagle model

The white-tailed eagle (*Haliaeetus albicilla*) is a box-UV entity model with 18 cubes on a 128 × 64 skin.
`white_tailed_eagle.py` defines every part once and writes it out wherever it is needed:

| File | What it is |
| --- | --- |
| `art/eagle/white_tailed_eagle.bbmodel` | Blockbench project (Modded Entity, box UV) with the skin embedded, for painting |
| `art/eagle/white_tailed_eagle_uv_template.png` | The skin at 8× scale: every face outlined and shaded by direction, the larger ones named (north, up, …), each cube named or numbered with a key below |
| `src/main/resources/assets/riversandroots/textures/entity/white_tailed_eagle.png` | The skin the game uses, painted in Blockbench |
| `src/client/java/dev/riversandroots/client/model/WhiteTailedEagleModelData.java` | The same parts for the game |

## The skin

The skin is pixel art painted in Blockbench with its brush, a texel at a time, and checked on the model in the
game's poses ([preview](white-tailed-eagle-preview.png); those are Blockbench renders, not in-game screenshots). The
adult's field marks:

- **Head and neck:** pale buff to cream, a little darker on the nape, blending into the brown mantle.
- **Eye and bill:** a pale yellow iris with the pupil forward, under a slightly darker brow; a heavy yellow bill,
  paler at the cere and darker at the hook.
- **Back:** a scalloped brown mantle with pale feather tips, darkening to the rump.
- **Upperwing:** mottled pale coverts with a faint pale-tipped bar over blackish secondaries and primaries. The
  perched bird folds its wing upper side out, so this is also the folded wing on its flank.
- **Underwing:** dark brown coverts over blackish flight feathers.
- **Underparts:** brown with buff streaks at the breast, dark at the vent; brown feathered thighs, then bare yellow
  shanks and toes with black talons.
- **Tail:** white, greyer at the base where the brown coverts lie over it.

## Repainting or touching up the skin

1. Open `white_tailed_eagle.bbmodel` in Blockbench and paint on the model or the texture. Save the texture over
   `src/main/resources/assets/riversandroots/textures/entity/white_tailed_eagle.png` (right-click it in the Textures
   panel, then Save As). Or paint that PNG in any editor, with `white_tailed_eagle_uv_template.png` scaled down to
   128 × 64 as a guide layer. Keep it 128 × 64.
2. The right wing, leg and foot mirror the left and share its pixels, so each feather is painted once.
3. The model rests with its wings spread flat and its legs hanging; the game folds the wings, stands the body upright
   on a perch and tucks the legs in flight. Paint the upper and lower faces of the wings both: you see the upper side
   from above and on the folded wing of a perched bird, the underside as it circles overhead.
4. Painting needs no code change: rebuild the mod and the new skin is in game.

Field marks to aim for, from the [RSPB](https://www.rspb.org.uk/birds-and-wildlife/white-tailed-eagle) and
[BTO](https://bto.org/understanding-birds/birdfacts/white-tailed-eagle): a brown body and coverts with darker flight
feathers, a paler, buff to cream head and neck that grows paler with age, a short, wedge-shaped white tail, a heavy
yellow bill, pale yellow eyes and yellow feet. Juveniles are darker all over, with a dark bill and a dark tail.

## Changing the shape

Edit `PARTS` in `white_tailed_eagle.py` and run it again:

```bash
python3 art/eagle/white_tailed_eagle.py
```

That rewrites the Blockbench project, the template and the Java model. It **keeps the painted skin**. Moving a cube
keeps its pixels, but resizing one changes the skin layout, so the old painting no longer lines up; then start again
from a flat base coat with (this throws the painted skin away, so keep a copy):

```bash
python3 art/eagle/white_tailed_eagle.py --repaint
```

The script needs Python 3 and Pillow.

## Animation

The animation is not in the model: `EaglePose.java` works out the joint angles (perched, feeding, gliding, flapping,
banking and stooping). Each wing is three parts, the arm (forearm and secondaries), the hand and the primaries, and
the wrist between arm and hand does the work:

- **Perched**, the wing folds in a Z down the flank as a real one does. The arm points forward, upper side out and
  leading edge up, from a shoulder slid back to where the elbow would be (the model has no humerus). The hand folds
  back from the wrist under it, so the primaries lie alongside the tail.
- **Flapping**, the hand spreads and twists leading edge down on the downstroke, then the wrist flexes on the upstroke,
  sweeping the hand back and turning it up. The hand lags the arm, so the tip whips.
- **Stooping**, the arms sweep back and the hands fold right back along the body.
- **Feeding**, it mantles: the wings half open and droop forward over the kill, the primaries down at the ground.
- **Opening and closing**, the wings move ahead of the body. The folded wing first rolls up off the flank about the
  forearm, hinged at its leading edge, so the hand under it lies level, pointing back; then the arm swings out and up
  and the hand sweeps out with it. The hand never hangs below the body or reaches the ground on the way; landing runs
  the same in reverse.

`EaglePoseTest` checks the shapes (which way the folded wing faces, where the primaries end, the wrist on each stroke)
and steps a take-off and landing tick by tick to make sure no wing goes through the ground and the opening hand
never hangs. It also writes sample
poses to `build/eagle-poses.json` for checking.
