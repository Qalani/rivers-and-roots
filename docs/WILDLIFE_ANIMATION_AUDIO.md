# Wildlife animation sound coverage — 1.24.0

Every named animation state in the heron, beaver and water-vole render paths has a sound mapping: **17 heron phases, 17 beaver activities and 8 vole activities**. Movement overlays also use Minecraft's real footstep callbacks and a shared water-sound gate. The existing 64 recorded clips remain available; the additional foley references Minecraft's own sound events through named mod events and subtitles.

Small continuous movements within a pose share its quiet breathing or rustling track: blinking, looking, whisker movements and tail adjustments do not each start a new recording every render frame. Actions use their contact frames. Long held poses retain quiet cyclic sound, while an interrupted action immediately loses its future cues.

## Herons

| Rendered state | Corresponding sound |
| --- | --- |
| Idle | Soft feather/foot adjustment at the idle leg-shift frames, quiet breathing, occasional existing heron calls; actual walking uses foot contacts |
| Scanning | Neck/feather rustles during the two searching head turns |
| Striking | Beak snap at the extension; the real water strike supplies its splash, and a successful fishery grab supplies its mouth contact |
| Recovering | Swallowing when a fish is actually held; otherwise a beak closing sound, or feather movement after an abandoned scan |
| Preening | Three soft feather brushes across the bill's grooming strokes |
| Stretching | Wing sounds during opening and folding |
| Shaking | Two feather rustles during the body shake |
| Take-off | Foot/water push-off and three fast power-stroke sounds during the 20-tick transition |
| Flying | Wingbeats follow the 24-tick render cycle; gliding uses one wing-settle rustle and no fictitious repeated wingbeats |
| Landing | Three fast braking strokes and the final foot/water contact |
| Resting | Settling feathers and quiet breathing |
| Sleeping | Settling feathers and soft breathing on the visible breathing cycle |
| Sheltering | Huddling rustle, continuing breathing and occasional feather adjustment throughout a long storm |
| Feeding | Two mouth/food sounds during the feeding dips |
| Building a nest | Grass/twig sounds during the three bill placements |
| Watching | Feather movement accompanying the two head/neck turns |
| Bill wiping | Three dry bill-brush contacts |

Fast take-off and landing use the existing wing recordings at approximately 1.94 pitch, with small individual variation. Even the longest 0.55-second take finishes within the six-tick power-stroke interval. Cruise uses its ordinary pitch and quieter level. The sound cursor reads the same world-time/UUID offsets used by the flight renderer, including the glide section.

## Beavers

| Rendered state | Corresponding sound |
| --- | --- |
| Idle | Soft fur adjustment, quiet breathing and the existing occasional chatter |
| Walking | Actual mud/paw contacts |
| Swimming | Quiet water strokes matched to the swimming cycle, shared with native movement-water contacts |
| Gnawing | Existing gnaw recordings, starting near the first visible bite and spaced 42 ticks apart |
| Carrying construction materials | Initial wood grip/shift, occasional load movement and actual foot/water contacts |
| Building | Soft mud-working/paw sounds during the work pose; physical block effects still accompany real block changes |
| Resting | Settling fur and slow breathing |
| Fleeing | Startled body/fur movement and real foot/water contacts |
| Grooming | Soft fur/paw brushes across the grooming motion |
| Tail slap | The existing splash on water, or a softer mud impact on land |
| Hauling a branch | Wood grip/shift, occasional movement of the load and foot/water contacts |
| Dragging a full log | Initial timber settling, then gentle wood scrape/creak only while the log is actually moving |
| Depositing | Small preparation shift followed by a separate sound when real timber actually changes inventory |
| Foraging | Body/fur movement and real foot/water contacts |
| Carrying food | Quiet food/fur handling, with foot/water contacts; no eating sound while travelling |
| Eating upright | Settling into the seated pose and the existing crunch recordings every 40 ticks |
| Sleeping after a meal | Settling, low breathing and the existing occasional snores; a breathing clip is withheld if a snore occurred in the last 60 ticks or is due within the next 60 ticks |

The movement check rejects initial position assignment, teleports and vertical bobbing, so they cannot fabricate dragging sounds. Snore variation now has an independent audio seed instead of consuming the meal-choice random stream. The breathing guard only reads the existing snore deadline: it does not move that deadline or alter the nap. Its 60-tick margin covers the longest pitched breathing sample (approximately 55 ticks). Nap duration, food ownership and meal behaviour are unchanged.

## Water voles

| Rendered state | Corresponding sound |
| --- | --- |
| Idle | Quiet vegetation/fur movement and sniffing/breathing with the body motion; existing occasional squeaks |
| Scurrying | Tiny actual paw contacts |
| Swimming | Soft, quick water movement on a bounded swimming cadence |
| Peeking | Vegetation brushing as the body rises, then a soft sniff/breath |
| Carrying grass or food | Quiet handling/vegetation movement and actual foot/water contacts |
| Nibbling upright | Seat/grass rustle and the existing nibble recordings every 36 ticks |
| Hiding | Vegetation brushing as the body lowers, then very quiet breathing |
| Fleeing | Startled vegetation/fur movement and real foot/water contacts |

## Timing, volume and compatibility

The pure `WildlifeAnimationAudio` cursor emits a bounded bit mask. It has no pathfinder, world scan, block access, inventory operation or gameplay random source. Repeated calls for the same tick cannot duplicate contacts. It does not replay skipped keyframes after loading or a clock jump. Its gates also prevent a pose-water sound from duplicating a native movement-water sound on the same tick.

`WildlifeSoundEffects` supplies each species' timbre and level. All new cues use the existing `wildlifeSoundVolume` setting, Minecraft's Friendly Creatures slider and the vanilla `Silent` flag. Dead entities do not continue normal pose sounds. Breathing is suppressed when submerged.

Injury and death retain Minecraft's normal lifecycle timing. Only each species' own custom hurt/death events use the explicit-seed native-voice helper, which can play the death cue while health is zero. Other vanilla events retain their ordinary implementation.

Nine unit tests cover every state under wet/dry and moving/still conditions, interrupted actions, reloads, duplicate ticks, glide timing, meal cadence, contact gates, movement rejection, long held poses and clock rewind. Two real ServerWorld tests additionally exercise the injury/death hooks, world/entity random-stream preservation, unchanged entity state and audio dispatch without loading absent terrain. Executed results are recorded in the release's validation report.
