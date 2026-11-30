# Beaver meals and full-belly naps — 1.15.0

Beavers can now collect dropped woody items and apples, carry one mouthful to a dry meal spot, and sit upright to eat it in their front paws. This uses the actual dropped item: a pile of several logs loses only one log per pickup, and the remaining items stay in the world.

## Watching a meal

A beaver with an empty mouth periodically looks for suitable items within 16 blocks. Wood carried for building is delivered to the colony stockpile before the beaver considers a snack. A beaver can swim out to floating items and bring them ashore.

The first choice for a meal spot is safe ground beside its lodge. If the lodge does not exist or no suitable route is available, the beaver looks for a nearby dry shoreline. It carries the food in its mouth during the journey, then transfers it to a separate two-paw grip for the upright eating animation. Chewing takes roughly five to eight seconds, with matching item crumbs and eating sounds.

A normal sitting is one item. When at least four edible items are available, there is a 25% chance of a four-item sitting: the beaver collects, carries and eats each portion separately. A stack of four counts as four items, even if Minecraft has merged the drops into one item entity.

After a large sitting the beaver lies down, closes its eyes and sleeps. Three portions produce a three-to-four-minute nap; four produce a four-to-five-minute nap. The body gently breathes, quiet snoring plays occasionally, and little Zs float upwards. These durations use normal game ticks, so pausing a single-player world pauses the nap too.

Damage, a frightening nearby player, low air or flooding interrupts the rest. The beaver keeps an uneaten mouthful through an ordinary interruption and resumes safely afterwards. Its remaining nap time and held food survive saving and reloading. It returns to ordinary activities after the nap, with a short interval before another meal.

## Suitable food

The food list follows Minecraft's item tags so tagged wood from other mods can participate. It includes logs and wood, planks, saplings, sticks, apples, bamboo, common wooden building components, signs, boats, bowls, ladders, wooden tools and several wooden crafting blocks. Filled containers and items carrying block-entity data are left alone.

This is dropped-item behaviour: the meal system does not eat placed wooden buildings, containers or crops. Tree felling and construction retain their own existing rules. New pickups respect the `mobGriefing` game rule.

An unreachable item is skipped. If a beaver already has a mouthful but cannot find or reach a safe dinner spot, it eventually puts that item back into the world rather than remaining stuck. The same food cannot become both a meal and stockpile timber.

## Customising food with a data pack

Add or remove entries through the `riversandroots:beaver_food` item tag at:

`data/riversandroots/tags/item/beaver_food.json`

Using `"replace": false` adds to the supplied food list. Using `"replace": true` replaces it with your chosen items or item tags. Container-content protection still applies.
