# kissmod

**kissmod** is a Minecraft mod for **NeoForge 1.21.1** that adds affectionate interactions between players:
cinematic kiss scenes, head pats, gifts, shared meals, snowball fights, love letters, custom music discs and soap
bubbles.

- **Current version:** 1.28.0
- **Minecraft:** 1.21.1
- **Loader:** NeoForge 21.1.x
- **Side:** required on both the server (host) and every client
- **Changelog:** [CHANGELOG.md](CHANGELOG.md)
- **License:** [MIT](LICENSE) (bundled JLayer: LGPL-2.1, see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md))
- **Optional integrations:** [Carry On](https://www.curseforge.com/minecraft/mc-mods/carry-on),
  [Waystones](https://www.curseforge.com/minecraft/mc-mods/waystones)

> **About AI use:** this mod was made with heavy help from an AI assistant (Claude by Anthropic), which wrote most
> of the code from my ideas, descriptions and in-game testing. All features, balance and polish were directed and
> play-tested by me.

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
Lists every player on the server. Sending love delivers an animated letter: an envelope flies in, opens and shows a
note with the sender's signature, surrounded by hearts; a message is also posted to chat. Several phrase variants for
the first letter, reminders and the chat message. 30-second cooldown.

### Integrations
- **Carry On** — carry a player to a bed and right-click it to tuck them in. They can get up with the normal
  "Leave Bed" button; another player can also wake them with an empty-hand right-click.
- **Carry On + Waystones** — right-click a waystone while carrying someone to open its menu and teleport together.
  Every carried player pays the same experience cost as you; each carried animal costs +1 level for whoever
  carries it. A side panel in the Waystones screen lists who is travelling with you and whether they can afford it.
- **Vanilla Pets** — pets of the kissing players gather around kiss scenes (uses the public `KissServer.sceneCenter`
  / `sceneBed` methods).

### Items
- **Blank Disc** — burn any `.mp3` from the `kissmod_music` folder onto a disc; it plays for everyone nearby.
- **Bubble Wand** — hold right-click to blow soap bubbles (50 bubbles per charge). The wand does not break when
  empty and is refilled with Soap Solution.

### Crafting

| Result | Recipe |
|---|---|
| Bubble Wand (empty) | Bamboo + any glass pane (`c:glass_panes`, shapeless) |
| Bubble Wand (charged) | Bubble Wand + Soap Solution (shapeless; the bottle is returned) |
| Bottle of Fat | Water Bottle + raw porkchop, beef or mutton (brewing stand) |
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

The optional integrations are compiled against jars that are **not** included in this repository. Put these files
into a `libs/` folder next to `build.gradle` before building:
`carryon-neoforge-1.21.1-2.2.8.jar`, `waystones-neoforge-1.21.1-21.1.48.jar`, `balm-neoforge-1.21.1-21.0.68.jar`
(download them from CurseForge or Modrinth).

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
| 1.26 | Full hearts in the love menu, animated love letters, more phrases, Carry On: tuck a player into bed |
| 1.27 | Carry On + Waystones: teleport together with carried players and animals |
| 1.28 | Pets moved to the separate Vanilla Pets mod; automatic doors removed; tucked players can get up; API for Vanilla Pets |

See [CHANGELOG.md](CHANGELOG.md) for full details of every release.
