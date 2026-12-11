# kissmod

**kissmod** is a Minecraft mod for **NeoForge 1.21.1** that adds affectionate interactions between players:
cinematic kiss scenes, head pats, gifts, shared meals, snowball fights, custom music discs and soap bubbles.

- **Current version:** 1.25.0
- **Minecraft:** 1.21.1
- **Loader:** NeoForge 21.1.x
- **Side:** required on both the server (host) and every client
- **Changelog:** [CHANGELOG.md](CHANGELOG.md)

---

## Features

### Kiss scenes
Both players hold the kiss cone and face each other to start a cinematic cutscene. The scene is chosen at random
from the variants available at that spot:

| Variant | Description |
|---|---|
| **Standing** | Two camera orbits; several pose combinations (waist hug, hands on cheeks, arms around the neck, and more). |
| **Dip** | A dance-style dip: one partner leans the other back. |
| **Bed (side by side)** | Available when a free bed is nearby. Single beds and properly placed double beds are supported. |
| **Bed (on top)** | One partner lies in the middle of the bed, the other sits astride and leans down for the kiss. |

The leading role goes to the player who initiated the kiss 70% of the time. Every 5th, 10th, 50th and 100th kiss
between the same two players is celebrated with hearts, fireworks and a large counter above the couple;
the 50th and 100th kisses also include an extended camera move.

### Actions (key I)
The action depends on the item in the main hand:

| Item | Action |
|---|---|
| Empty hand | Head pat |
| Flower | Give a flower (sometimes with a kiss on the cheek) |
| Food | One of several shared-meal scenes; harmful food results in a "yuck" scene |
| Snowball | A playful snowball fight with cover and dodging |
| Any other item | Hand the item over |
| Food or drink + mouse wheel | Eat or drink it yourself, with its own short cutscene |

### Love menu (key U)
Lists every player on the server. Sending "❤ Player loves Player!" posts a message to chat and highlights it for the
recipient. 30-second cooldown.

### Items
- **Blank Disc** — burn any `.mp3` from the `kissmod_music` folder onto a disc; it plays for everyone nearby.
- **Bubble Wand** — hold right-click to blow soap bubbles (50 bubbles per charge). The wand does not break when
  empty and is refilled with Soap Solution.

### Crafting

| Result | Recipe |
|---|---|
| Bubble Wand (empty) | Bamboo + any glass pane (`c:glass_panes`, shapeless) |
| Bubble Wand (charged) | Bubble Wand + Soap Solution (shapeless; the bottle is returned) |
| Bottle of Fat | 2 raw meat (porkchop, beef or mutton) + Glass Bottle (shapeless) |
| Lye | Water Bottle + Charcoal (brewing stand) |
| Soap Solution | Lye + Bottle of Fat (brewing stand) |
| Blank Disc | 8 coal in a ring |

---

## Controls

| Key | Action |
|---|---|
| **Y** | Toggle the kiss cone / accept an invitation |
| **I** | Item action (see above) |
| **I + mouse wheel** | Eat or drink the held item yourself |
| **U** | Open the love menu |
| **Shift** (both players, 1 s) | Skip the current cutscene |

All keys can be rebound under *Controls → kissmod*. During cutscenes the HUD is hidden (F1), including F3 and most
overlays added by other mods.

---

## Commands
All commands require operator permissions (level 2).

| Command | Description |
|---|---|
| `/kissbot [pos]` | Spawn a test dummy that always accepts. `/kissbot remove` removes all dummies. |
| `/kissvariant <random\|orbit\|dip\|bed\|bedside\|bedtop>` | Force a kiss variant for testing. |
| `/kisscount <player> <player>` | Show how many times two players have kissed. |
| `/kisscount <player> <player> set <n>` | Set the counter; the next kiss will be number *n + 1*. |

---

## Building
```
./gradlew build
```
The mod jar is written to `build/libs/kissmod-<version>.jar`. Java 21 is required.

---

## Version history (summary)

| Version | Highlights |
|---|---|
| 1.0 – 1.2 | Kiss cone and invitations, cinematic cutscene, three kiss variants (standing, dip, bed) |
| 1.3 – 1.7 | "Inverted shadow" cone effect, cooperative skip, invulnerability during scenes, safety checks |
| 1.8 – 1.11 | Item actions: head pat, flowers, item hand-over, shared-meal scenes |
| 1.12 – 1.21 | Emotion animation layer, snowball fights with cover, blush effect, obstacle-aware camera |
| 1.22 | Eating and drinking yourself, with a cutscene |
| 1.23 | Custom music discs from `.mp3` files |
| 1.24 | API for the mimiCutie mod; closer hostile-mob check |
| 1.25 | Love menu, kiss counter with celebrations, "on top" bed scene and double beds, livelier animations, soap bubbles |

See [CHANGELOG.md](CHANGELOG.md) for full details of every release.
