# Fishery animation and sound coverage — 1.25.0

Every rendered crew gesture and working-skiff animation family has a corresponding sound cue. Short actions use their action clock or a pose transition. Continuous idle motion, water bobbing, cloth flutter and gentle rod/bobber movement use quiet periodic cues. All audio remains positional, respects the corresponding crew/skiff volume controls and vanilla `Silent`, and is emitted by the server.

Version 1.25 retains the 1.24 sound definitions and all licensed recordings unchanged. Delivery workers reuse these cues for their real source pickup, walking, personality exchange, reversed loading handover, receiving handover and storage deposit. Boat cargo is shown in an open parcel for non-fish items. Empty crafted hulls have no operator gestures, crew voice or fishing equipment; staffed delivery boats keep their fishing equipment stowed. A successful fishing-time inventory insertion now triggers a short actual-catch lift, retrieval/splash cue and effort voice; a failed insertion into a full hull does not trigger a false catch cue. Native audio decoding/playback evidence from 1.24 remains historical; executed checks for this release are in `VALIDATION.md`.

## Crew and dockhand

| Animation | Corresponding sound | Timing and variation |
| --- | --- | --- |
| Idle head looks and small arm movements | Quiet thinking/chuckling/grumbling plus a clothing rustle | Independent sparse ambient deadline for each saved identity; personality adjusts the voice |
| Wave | Greeting and sleeve rustle | Both roles and all four variants; separate speaking turns |
| Hat tip | Greeting and hat/clothing rustle | Rustle during hat contact; previously silent variants now have cues |
| Nod | Brief acknowledgement and clothing movement | Both participants answer; all variants have cues |
| Cheer and small celebratory hop | Cheer plus clothing/landing rustle | Follows the raised-arm gesture; variant and personality affect the voice |
| Chat and storytelling | Alternating phrases plus gesturing rustle | A storyteller can add a third phrase after the reply |
| Banter/argument | Indignant phrases and gesturing rustle | Speaker, reply and final comment are separated; animated annoyance has a matching voice |
| Shrug | Questioning/grumbling phrase plus sleeve rustle | Both roles and every shrug variant |
| Showing the catch | Proud cheer, interested reply and clothing movement | Uses the existing real-cargo gesture; audio never grants fish |
| Offering hands during a handover | Clothing movement and a small effort sound | Giver cue while reaching and lifting the existing offered fish |
| Hands meet and fish transfers | Soft cargo movement and receiver acknowledgement | Only when the real transferred flag changes at/after contact; exactly once per handover |
| Hands separate after transfer | Giver acknowledgement and settling rustle | Distinct later beats; no replays after a mid-handover reload |
| Walking and returning while carrying | Tiny wooden footsteps | Only after real movement; shares the renderer's `.45`-radian leg phase |
| Unloading into the fishery | Quiet arm/clothing movement, then cargo sound and effort | Cargo sound requires an actual decrease in the dockhand's carried stack; full storage does not produce false deposits |
| Collision surprise and flailing | Surprised voice | Each of four reaction variants has its own offset |
| Falling onto the seat | Muffled clothing/body impact | During the lowered-body portion of the collision pose |
| Pushing upright | Clothing movement and effort voice | During the existing recovery pose |
| Annoyed look, pointing or shrug after a collision | Grumble | After getting up; all variants have a complete sound timeline |
| Injury and death | Crew reaction voice | Minecraft's normal hurt/death timing with explicit independent packet seeds |
| Player greeting/inspection and handing the catch to a player | Greeting or handover/grumble | Existing interaction gates prevent repeated-click noise |
| Swaying and whistling | Two short whistled phrases, at the Cogling's own pitch, as the music notes drift up | Four original tunes; show-offs whistle a little louder; less likely in rain |
| Sitting down for a rest | Clothing rustle, then a tap as it sits and as it gets up | Not chosen in rain |
| Winding its own key | Rustle, three ratchet taps and a chuckle | All personalities |
| Sneezing | Rustle as it winds up, surprised voice on the sneeze | A small puff of cloud particles on the client at the sneeze |
| Swatting a fly | Two taps on the swats, then a chuckle or grumble | Variant decides whether it got the fly |
| Dancing a jig | A tap on every step of the dance | Less likely in rain |
| Stargazing | Rustle as it leans back, then a contented hum | Clear nights only |
| Asking for room at a doorstep | Effort, greeting or chatter, by variant | Four request variants |
| Stepping aside | Surprised, greeting or grumble, by variant | Four answer variants |
| Hug and high five | Cheer | Hands meet the partner's |
| Handshake | Greeting | Hands meet and pump |
| Squabble | Grumble | Both sides |
| Taking a load at the door | Effort from the giver, handover from the taker | The real stack moves once, at the moment the hands meet |
| Rock, paper, scissors | One calls the throw; then each reacts in turn, the winner with a cheer and a loser (both, on a draw) with a grumble | Outcome decided on the server |

The seven existing voice pools also include suitably raised-pitch vanilla villager events. The original licensed vocal recordings remain available. Minecraft's sound pitch changes both pitch and playback speed, and the small workers keep their existing stable per-identity voice variation. Clothing, footsteps and cargo use lightweight vanilla-event references with their own subtitles. Minecraft audio files are not redistributed.

## Skiffs, fishing equipment and attachments

| Animation | Corresponding sound | Timing and variation |
| --- | --- | --- |
| Paddles during real travel | Existing varied paddle recordings | Requires actual horizontal water movement; no travelling loop while a hull is blocked |
| Hull movement and timber flex | Existing occasional creaks | Short positional recordings with independent deadlines |
| Gentle bobbing at rest or while fishing | Quiet water lapping | Sparse water-only cue; no continuous loop |
| Raising and casting the rod | Fishing-cast sound | Once when the tracked rod crosses the casting angle |
| Bobber and line enter the water | Small water sound | Once when fishing begins |
| Bobber drift and gentle rod adjustments while waiting | Quiet water lapping | Same bounded fishing ambience; no cue per rendered oscillation |
| Retrieving the line, lowering the rod and catch-lift phase | Reel/retrieval sound and small effort voice | Once per retrieval; a paused pose or collision interruption cannot repeatedly replay it |
| Hulls make real contact | Existing wooden bump | One contact sound for the pair, followed by the separate crew reaction timelines |
| Mooring | Existing wooden settling sound | On the actual transition to the secured berth |
| Mooring rope settling as the boat bobs | Very quiet mooring creak | Periodic while the rope is actually present |
| Unmooring | Small knot-release sound | On a real secured-to-unsecured transition; suppressed for collision-only rope changes |
| Pennant flutter | Tiny cloth rustle | Uses the same `.09`-radian wind phase and UUID offset as the rendered cloth; alternate full flutters are audible |
| Installing, replacing or removing a pennant | Existing cloth, wood and shear sounds | At the actual attachment interaction |
| Hull injury/death rocking | Wooden impact and crew hurt/death voice | At the real damage event; no extra inventory or navigation action |

## Guards and validation

`FisheryCrewAudio` owns paired voice turns, garment/step/cargo cues, the handover audio clock and the four collision timelines. `FisherySocialState` drives social and handover cues from the already shared animation clock. `FisheryDockhandEntity` emits walking and unload cues only after the real movement or inventory change. `FisherySkiffAudio` observes synchronized rod/fishing/mooring states and the pennant clock without advancing them.

The sound-only helpers use no navigation calls, habitat scans or behaviour random draws. The skiff helper performs a loaded-checked fluid lookup only when a water sound is due. Reloads initialize audio pose observations quietly. Muted, silent or absent actors do not accumulate a later burst of missed sounds.

The focused unit coverage includes all social roles/variants, non-overlapping paired turns, handover contact and reload/duplicate guards, all collision phases, paused/reloaded rod poses, walking foot contacts and cloth timing. The real-server animation-audio regression exercises the timelines on registered skiff and dockhand entities and checks that complete saved state, actual mixed cargo, identity and behaviour randomness remain unchanged. Existing physical handover, collision and dockhand route regressions run in the complete gameplay suite.
