# Where Rivers and Roots could go next

> Status in 1.22.0: the Riverkeeper building collection, persistent crew personalities and water voles are now implemented. The remaining ideas below are proposals. See CREW_AND_WATER_VOLES.md for the shipped features.

The Riverkeeper building collection is now implemented in 1.21.0; see RIVERKEEPER_BUILDING_COLLECTION.md. The remaining entries below are proposals for later releases. The strongest direction is to make a restored river feel increasingly alive and recognisable, with useful things to observe and build.

## Recommended sequence

1. **A river diary and individual personalities.** Give the player a lasting record of the river and its residents, then use that record to unlock modest cosmetic rewards.
2. **Water voles and living riverbanks.** Add a small, approachable species with bank-cover requirements and behaviours that complement the beavers and herons.
3. **A Willow Fen river region.** Bring the wildlife, restoration and building systems together in a coherent place, with new plants, backwaters and small structures.

An otter would be my alternative second step if the priority is a highly expressive, playful animal.

## Feature proposals

| Idea | What the player would experience | Relative scope |
| --- | --- | --- |
| River diary and field notebook | Entries for a chick's first flight, a new beaver lodge, the first returning fish and a recovered river reach; sketches and a changing reach map | Small to medium |
| Persistent crew personalities | A shy worker, a show-off, a grumbler or an enthusiastic greeter; different preferences for existing gestures, nicknames and small visual details | Small to medium |
| Water voles | Brief peeks from bank burrows, carrying grasses, sitting to nibble, short swims and disappearing safely into cover | Medium |
| Otters | Playful dives, floating rests, investigating boats, rolling or sliding on suitable banks and family interactions | Medium to large |
| Small river life | Local dragonfly flights, occasional insect hatches, freshwater mussel patches and an observation or sampling kit | Medium |
| Fish passage projects | A fish ladder or bypass channel with a clear connection to fish movement and nearby abundance patches | Medium to large |
| Willow Fen river region | Willow islands, shallow backwaters, reed-lined channels, muddy banks and pockets of open water, with region-specific restoration goals | Large |
| Chalk-stream-inspired river variant | Pale gravel beds, spring pools, bright shallows and flowering aquatic vegetation, with a different visual identity and task mix | Large |
| Gentle seasonal river rhythms | Occasional migrations, plant flowering, insect emergence and seasonal catches without requiring a constantly simulated fluid system | Large |
| Catchment projects | Several surveyed reaches contributing to a shared downstream recovery project, with visible local benefits and a useful overview map | Large |

## Make the next mob distinct

### Water vole

A water vole would add activity close to the player's feet: a nose in a burrow entrance, a quick crossing between plants, a sit-down nibble or a brief swim. Its contribution would be **living riverbank habitat**, rather than more construction or another large fishing bird.

A manageable first implementation would use a short behavioural loop: leave a claimed burrow, find a nearby suitable plant, collect a small portion, eat under cover and return. Burrows should occupy deliberately chosen bank cells and respect player buildings. Habitat targets could concern covered banks and connected refuge patches, giving restoration a clear, visible payoff.

### Otter

An otter would be the stronger choice for expressive animation: dives and resurfacing, grooming, a floating rest, carrying a fish and a few playful interactions. Existing swimming and shoreline navigation provide a starting point, but an otter should have its own locomotion and social repertoire.

Fishery interactions should be occasional, readable events. The animal could investigate a returning boat, receive a fish through a specific player-enabled interaction, or watch from the bank. Constant theft would undermine the fishery instead of making it more charming.

## Give restoration lasting identity

The diary could record milestones automatically while keeping rewards modest and attainable. Useful entries might include:

- The first successful clutch of heron eggs in a surveyed reach.
- A beaver completing its lodge and creating a usable pool.
- A river reach supporting several distinct habitats.
- A fishing crew returning from a newly restored patch.
- A previously sparse bank developing enough cover for a new resident species.

Cosmetic rewards would suit this system: a fishery pennant, a carved sign, a different reed hat or a small ornament for the survey table. The diary should celebrate events and help the player understand the river, without becoming another expensive progression grind.

## Build a region before a huge biome overhaul

The Willow Fen concept could first appear as a special river region within the existing generation system. That would let the mod add a distinctive place while retaining connected rivers and familiar restoration rules. A later expansion could broaden it into a larger wetland biome once its plants, animal behaviour and navigation are established.

Small landmarks would give exploration a purpose: a willow island with a protected nesting site, a spring feeding an open pool, or a chain of shallow backwaters that the player can reconnect. These should use the same habitat rules that the survey table explains, so attractive scenery also has understandable gameplay value.

## Keep the river responsive as it grows

Future features should reuse the existing world-specific habitat caches and shared decision budget. Persistent traits and event choices can be infrequent; movement and animation should remain smooth. New residents need bounded local populations, explicit failure recovery and safe handling of unloaded areas from their first implementation.

Before a large content expansion, the practical polish checklist is: no indefinite AI states, clear reward feedback, conserved items during every handoff, and reliable migration of existing worlds. Then add one new gameplay loop at a time, with observable behaviour rather than large numbers of hidden systems.
