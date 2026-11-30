# River sounds — 1.24.0

This release uses **64 distinct short audio clips** and vanilla sound references across **53 sound events** to Rivers and Roots for Minecraft Java **1.21.1 Fabric / Java 21**. Existing worlds and creatures receive the new sounds automatically.

## What you will hear

| Resident or object | New sounds | Behaviour |
| --- | --- | --- |
| Heron | Three calm calls, three sharper reactions, two wing-flap takes and three shared splash variants | Occasional calls while awake; faster flap sounds during take-off and landing; splashes at fishing strikes; cries on injury and nest defence |
| Beaver | Four chattering phrases, three reaction phrases, three gnaws, three eating takes and three snores, plus shared water splashes | Quiet activity, audible wood chewing and meals, occasional snores during the existing post-meal sleep, water tail-slaps |
| Water vole | Three squeaks and three nibbling takes | Sparse, close-range squeaks and quiet eating; no ambient calls while hiding, carrying food, fleeing or submerged |
| Fishery operators and dockhand | Three variants each for greetings, conversation, chuckles, grumbles, surprise and handovers | Speech follows existing gestures; personalities influence voice pitch, volume and the types of exchange; partners take turns |
| Fishery skiff | Four paddle strokes and three variants each of wood creaking, bumping and settling at a mooring | Gentle paddling only during actual water travel; occasional hull creaks; one bump per collision pair; one mooring sound on arrival |

The boat and dockhand voices are short nonverbal sounds. A familiar worker keeps a stable voice character through their existing saved identity. Every nod and hat-tip variant now has a voice or movement cue. Storytellers sometimes add another phrase; grumblers favour their existing grumbling exchanges.

Fish handovers are voiced at the actual transfer of cargo. This does not alter who owns the fish, the transfer timing, or the existing handover animation. Collision reactions follow each operator's existing fall/recovery variant.

## Variety without constant noise

Recorded events retain their distinct takes or temporal excerpts. The expanded animation cues reference 28 vanilla Minecraft event families, resolving to 100 existing game recordings, with individual pitch and level variation. The seven crew voice groups combine the licensed recordings with higher-pitched villager reactions. No Minecraft audio files are redistributed.

Ambient calls have separate, staggered deadlines per animal. Herons call roughly every 15–32 seconds when eligible, beavers every 14–30 seconds, and voles every 18–40 seconds. Sleeping, hiding, mouth-full and underwater checks suppress inappropriate ambient sounds; suppressed calls are not queued for a later burst. Voice cooldowns prevent repeated clicks from generating rapid greetings.

All clips are 44.1 kHz mono Ogg Vorbis with positional attenuation, so they become quieter at a distance. There are no permanent audio loops. Cadences are spaced to allow their samples to finish. All 53 events have English subtitles.

Audio scheduling uses small per-entity clocks and independent deterministic variation. It does not scan the river, request paths, force-load chunks, or consume the entity's gameplay random stream for new sound choices. Movement and animation tick rates remain unchanged.

## Volume controls

Minecraft's **Friendly Creatures** sound slider controls these sounds. The existing server/world configuration at `config/riversandroots.json` also accepts these independent multipliers:

```json
{
  "wildlifeSoundVolume": 1.0,
  "fisheryCrewSoundVolume": 1.0,
  "fisherySkiffSoundVolume": 1.0
}
```

Merge these fields into the existing file; keep the other settings. **0** mutes that group's new sounds, **1** is the default and **2** is the maximum. Restart the world/server after editing. Existing configuration files use the defaults when these fields are absent.

## Online sources and attribution

The custom recordings use 19 CC0 or CC BY 4.0 recordings/packs from Freesound and OpenGameArt. Full titles, authors, source URLs, licence links and modifications are in `AUDIO_CREDITS.txt`, included inside the mod JAR. `AUDIO_SOURCES.json` records exact excerpts, processing and hashes.

The grey-heron calls are genuine field recordings by **dobroide**, licensed CC BY 4.0. Beaver and vole voices are deliberately stylised adaptations of rodent voice foley and a guinea-pig whistle, rather than claimed authentic recordings of those species. Chewing uses real rodent chewing and gnawing foley. Beaver snoring uses softly adapted human snoring. Boat paddling uses a real wooden rowing-boat recording; mooring uses wooden settling and rowlock sounds.

Edited sources were trimmed, mixed to mono, filtered, level-adjusted, faded and encoded as Vorbis. Selected foley was lightly pitch-adapted. Source authors do not endorse the mod.

## Rebuilding the audio

The editable source bundle includes only used source recordings and the following portable scripts:

```bash
python3 art/audio/animals/process_animals.py
python3 art/audio/fishery/process_audio.py
```

Both require FFmpeg/FFprobe; the animal script also requires NumPy. The scripts preserve documented separate takes/crops. Decoded audio content is reproducible; container metadata may make independently encoded OGG file hashes differ.

## Updating

Replace the previous Rivers and Roots JAR with `rivers-and-roots-1.24.0.jar` in `mods`. Keep Fabric API installed and keep only one Rivers and Roots version. Update both client and server for multiplayer. No new world, resource pack, audio download or additional runtime dependency is needed.

See `VALIDATION.md` for the executed tests and their limits. The earlier 1.23 preview auditions the 64 unchanged custom clips; the new vanilla animation cues are documented below.

## Complete animation coverage

All 42 named wildlife states, every crew social role/variant, every collision reaction variant and the skiffs' working animations now have a corresponding sound. The detailed audit maps are in `WILDLIFE_ANIMATION_AUDIO.md` and `FISHERY_ANIMATION_AUDIO.md`.

Actions use the existing animation's contact frames or pose transitions: wing power strokes, preening strokes, bill wipes, nest placements, grooming, digging, footsteps, timber dragging, casting, reeling, fish handovers, falling and getting up. Minor continuous motion shares quiet, periodic breathing, cloth or water sounds. No recording starts on every rendered frame.

Paused/reloaded fishing poses do not repeatedly replay casts or retrievals. Footsteps and log scraping require real movement. Unloading cues require real transferred cargo. Beaver breathing is held around upcoming and recent snores so the longest breathing tail finishes before the next snore.

Minecraft's sound pitch changes pitch and playback speed together. Villager aliases are raised and mixed quietly for the small crew; per-worker identity still gives a consistent voice. Alias and entity pitch factors were checked together to preserve variation below the engine's cap. Native injury/death voices now also use explicit independent packet seeds, including the normal death hook after health reaches zero.
