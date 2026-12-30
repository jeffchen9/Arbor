# Arbor tree, bush and cactus design guide

How to design Minecraft trees, bushes and cacti with Arbor: every setting, what it looks like, and recipes for real species.
It is written for two readers: a person using the editor, and an AI agent using the MCP tools or writing the JSON.
Both change the same settings, so the names here work for both.

Installing, exporting, the command line and the WorldPainter plugin are in the [README](README.md).

**Pictures.** All pictures come from Arbor itself with Minecraft 26.4.1 textures. In a comparison, every tree has the same
seed and the label names what changes. A few pictures also leave out leaves or plants, or adjust another setting, to make
the effect visible. In wireframes, white is the trunk, orange the first branches, green the
next, then blue and purple.

## Contents

1. [Start here](#1-start-here)
2. [How a design works](#2-how-a-design-works)
3. [Writing values](#3-writing-values)
4. [Tutorial: a tree from nothing](#4-tutorial-a-tree-from-nothing)
5. [Simple settings](#5-simple-settings)
6. [Whole tree and trunk](#6-whole-tree-and-trunk)
7. [Placing branches](#7-placing-branches)
8. [Branch length, angle and bending](#8-branch-length-angle-and-bending)
9. [Crown shape](#9-crown-shape)
10. [Sun, wind and other forces](#10-sun-wind-and-other-forces)
11. [Leaves](#11-leaves)
12. [Turning the tree into blocks](#12-turning-the-tree-into-blocks)
13. [Choosing blocks](#13-choosing-blocks)
14. [Plant layers](#14-plant-layers)
15. [Biome colors](#15-biome-colors)
16. [Decorators](#16-decorators)
17. [Survival-friendly trees](#17-survival-friendly-trees)
18. [Species recipes](#18-species-recipes)
19. [Bushes](#19-bushes)
20. [Variation, slopes and forests](#20-variation-slopes-and-forests)
21. [Guide for AI agents](#21-guide-for-ai-agents)
22. [Checklist](#22-checklist)
23. [Troubleshooting](#23-troubleshooting)
24. [All settings](#24-all-settings)
25. [Cacti](#25-cacti)
26. [Conquest Reforged trees](#26-conquest-reforged-trees)

---

## 1. Start here

| You want | Do this |
|---|---|
| A tree like one Arbor already has | Open the nearest built-in design and use the [simple settings](#5-simple-settings) |
| A particular species | Find its kind of tree in the [recipes](#18-species-recipes) and start from that one |
| A tree that matches a photo | Follow the [tutorial](#4-tutorial-a-tree-from-nothing), shape first and blocks last |
| Ground cover or a shrub under 3 blocks | Make a [bush](#19-bushes) |
| A cactus | Make a [cactus](#25-cacti) |
| A tree of the Conquest Reforged mod's blocks | Set the design to [Conquest Reforged](#26-conquest-reforged-trees) |
| Trees players can chop down | Set the design to [survival](#17-survival-friendly-trees) |

The built-in trees, `presets/trees`:

![The nine built-in trees](guide-images/species-presets.png)

**In the editor:** choose **File > New From Preset**, then change settings on the pages **Tree** (**Bush** for a bush, **Cactus** for a cactus),
**Voxelizer**, **Biome**, **Decorators** and **Information**. **Simple** shows a few sliders and **Advanced** shows everything. **Save As**
writes the `.json` design.

**As an AI agent:** read [section 21](#21-guide-for-ai-agents) first. It has the order of tool calls.

## 2. How a design works

A design is one JSON file. Arbor reads it in this order, and it helps to work in the same order:

| Step | Part of the design | What it decides |
|---|---|---|
| 1 | `tree` | Height limit, size differences, biome |
| 2 | `levels` | The branches. The first level is the trunk; each later one grows on the level before it |
| 3 | `shapeControl`, `forces` | The outline that limits the crown, and what bends it |
| 4 | `leaves` | Clouds of leaf density around branches |
| 5 | `shapes` | Which thickness becomes logs, walls or fences, and how dense leaves must be to become a block |
| 6 | `blocks` | Which blocks those are |
| 7 | `plantLayers` | Grass, ferns and flowers on the foliage, which soften the blocky look |
| 8 | `decorators` | Pinecones, vines, moss, fungus, lichen |

Three more parts change the result as a whole: `simple` scales a finished design, `survival` holds what survival mode does
differently, and `type` makes the design a tree, a bush or a cactus.

Things to know before you start:

- **One block is one metre.** A 25 m birch is about 25 blocks tall.
- **A design plus a seed always gives the same tree.** Keep one seed while you design, and look at others at the end.
- **Branches start as smooth curves with a thickness** and only become blocks in step 5. If the shape is wrong, fix `levels`;
  changing blocks will not help.
- **Leaves are a density, not blocks.** Clusters overlap and add up. A block appears where the total is high enough.

### Species information

A design can say which species it is. All of it is optional, and none of it changes the tree. In the editor it is on the
**Information** page.

```json
"information": {
  "commonName": "Paper birch",
  "aliases": ["White birch", "Canoe birch"],
  "scientificName": "Betula papyrifera",
  "plantType": "tree",
  "leafType": "broadleaf",
  "leafHabit": "deciduous",
  "nativeRegions": ["British Columbia", "Ontario"],
  "habitats": ["upland forest"]
}
```

Use the same words for the same region or habitat in every design, so they can be searched. The sizes of one species each
hold their own copy.

## 3. Writing values

| Kind | How to write it | Meaning |
|---|---|---|
| number | `0.5` | One value |
| param | `0.5` or `{"base": 0.5, "treeVariance": 0.1, "branchVariance": 0.05, "profile": [[0, 1], [1, 0.4]]}` | A value with random differences and a curve |
| curve | `1` or `[[0, 1], [0.5, 0.8], [1, 0.2]]` | Points `[position, value]` with rising positions, joined up |
| range | `[0.2, 1]` | Lowest and highest |
| vector | `[1, 0, 0]` | x, y, z; y is up |
| weighted blocks | `"oak_wood"` or `{"oak_wood": 3, "spruce_wood": 1}` | One block, or a mix: here 3 to 1 |
| block rule | see [section 13](#13-choosing-blocks) | A mix in patches, by height or by branch level |

**Param.** `base` is the middle value. `treeVariance` moves it up or down once per tree, `branchVariance` once per branch,
each by at most the amount written. `profile` multiplies the value along a position from 0 to 1.

![No variance, some variance, large variance](guide-images/variance.png)

**Which way a profile runs.** This is easy to get wrong:

| Settings | Position 0 to 1 runs along |
|---|---|
| `generation`, `length`, `orientation`, `radius.absolute`, `radius.percentOfParent`, `break.spot` | the **parent**, so 0 is the lowest branch on the trunk and 1 the highest |
| `shape`, `noise`, `path`, a level's `forces` | the **branch itself**, so 0 is its base and 1 its tip |
| `radius.taper` | the branch itself |
| `leaves[].size`, `leaves[].strength` | the branch that carries the leaves |
| `shapeControl.radius` | the crown, from `crownBase` to the top of the tree |

Block names can have states, as in `sweet_berry_bush[age=3]`. `"off"` leaves a kind of block out; it works for every kind
except logs, plants and decorator blocks. A setting Arbor does not know is ignored and reported. A wrong value for a known
setting is an error.

## 4. Tutorial: a tree from nothing

This builds a small broadleaf tree. The complete design is at the end of the section.

![Trunk, boughs, branches, twigs](guide-images/tutorial-structure.png)

**Step 1: the trunk.** 15 blocks long and 0.6 in radius, so one block wide. The taper keeps it thick for most of its
length. `maxHeight` is a ceiling, so set it well above the tree.

```json
{
  "tree": {"maxHeight": 30, "sizeVariance": 0.1, "roll": {"base": 0, "treeVariance": 180}},
  "levels": [
    {
      "name": "trunk",
      "length": {"absolute": {"base": 15, "treeVariance": 1}},
      "noise": {"earlyAmount": 0.01, "lateAmount": 0.1},
      "radius": {"absolute": 0.6, "taper": [[0, 1], [0.6, 0.8], [1, 0.2]]}
    }
  ]
}
```

**Step 2: boughs.** Pairs every 1.6 blocks from 35% up the trunk. The profile on `length` makes the top ones shorter, which
rounds the crown. This step decides what species the tree looks like, so spend the most time on it.

**Step 3: branches** fill the space between the boughs. **Step 4: twigs** carry the leaves. Each level is about half as long
as its parent. Three levels above the trunk are enough for almost any tree.

![Wood, then leaves, then plant layers](guide-images/tutorial-blocks.png)

**Step 5: leaves.** Flat clusters on the twigs and branches. `leafBlockDensity` then decides how many become blocks.

**Step 6: plant layers.** Short grass on top of the foliage and the lower half of tall grass around it. This is what makes
the crown look soft instead of cubic.

**Step 7: look at it from every side and on other seeds.** Every seed must be a good tree.

![Front, side, three-quarter and top](guide-images/tutorial-views.png)
![Six seeds](guide-images/tutorial-seeds.png)

<details>
<summary><b>The complete design</b> (save as <code>guide_tree.json</code> and open it in Arbor)</summary>

```json
{
  "name": "guide_tree",
  "tree": {"maxHeight": 30, "sizeVariance": 0.1, "roll": {"base": 0, "treeVariance": 180}, "biome": "minecraft:forest"},
  "levels": [
    {
      "name": "trunk",
      "length": {"absolute": {"base": 15, "treeVariance": 1}},
      "noise": {"earlyAmount": 0.01, "lateAmount": 0.1},
      "radius": {"absolute": 0.6, "taper": [[0, 1], [0.6, 0.8], [1, 0.2]]},
      "flares": {"radius": 0.2, "height": 1.5, "pinch": 1.5, "lobes": 4, "noise": 0.3, "rootLength": 1.5, "rootHeight": 1}
    },
    {
      "name": "bough",
      "generation": {"mode": "interval", "first": 0.35, "last": 0.95, "frequency": 1.6, "count": 2, "spiral": 137.5, "spread": 0.2},
      "length": {"percentOfParent": {"base": 0.55, "branchVariance": 0.05, "profile": [[0, 1], [1, 0.4]]}},
      "orientation": {"startAngle": {"base": 0.3, "branchVariance": 0.04}},
      "shape": {"gravity": 0.01},
      "noise": {"earlyAmount": 0.04, "lateAmount": 0.2},
      "radius": {"percentOfParent": 0.6, "min": 0.06, "max": 0.29}
    },
    {
      "name": "branch",
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "alternate_random", "first": 0.25, "internodeLength": {"base": 1.5, "branchVariance": 0.3}, "spread": 0.3},
      "length": {"percentOfParent": {"base": 0.5, "branchVariance": 0.1, "profile": [[0, 1], [1, 0.45]]}, "min": 1.2},
      "orientation": {"startAngle": {"base": 0.28, "branchVariance": 0.05}},
      "radius": {"percentOfParent": 0.6, "min": 0.05}
    },
    {
      "name": "twig",
      "generation": {"mode": "flood", "count": {"base": 2.5, "branchVariance": 0.6}, "first": 0.25},
      "length": {"percentOfParent": 0.5, "min": 0.8, "max": 3},
      "orientation": {"startAngle": {"base": 0.35, "branchVariance": 0.06}},
      "radius": {"percentOfParent": 0.6, "min": 0.04}
    }
  ],
  "leaves": [
    {
      "parent": "twig",
      "generation": {"mode": "absolute", "count": 2, "first": 0.4},
      "size": {"base": 2, "branchVariance": 0.3},
      "scale": {"x": 1.3, "y": 0.45, "z": 1.3},
      "strength": {"base": 0.9, "branchVariance": 0.1},
      "falloff": 1.4, "noiseScale": 3, "noiseStrength": 0.6, "envelopeEdge": 0
    },
    {
      "parent": "branch",
      "generation": {"mode": "absolute", "count": 3},
      "size": {"base": 1.8, "branchVariance": 0.3},
      "scale": {"x": 1.3, "y": 0.45, "z": 1.3},
      "strength": 0.9, "falloff": 1.4, "noiseScale": 3, "noiseStrength": 0.6, "envelopeEdge": 0
    }
  ],
  "shapes": {
    "fullRadius": 0.35, "wallRadius": 0.3, "trunkFullRadius": 0.3, "thinCoverage": 0.8,
    "gateChance": 0.2, "openGateChance": 1, "impliedRadius": 0.042,
    "leafBlockDensity": 0.6, "tipCanopyDensity": 0.2, "voxelRandomness": 0.4,
    "smoothTrunk": true, "smoothRoots": true, "smoothWallDepth": 0.08, "smoothFenceDepth": 0,
    "deadBushChance": 0
  },
  "blocks": {
    "log": "oak_wood", "planks": "spruce_planks", "wall": "mud_brick_wall",
    "fence": "spruce_fence", "gate": "spruce_fence_gate", "button": "off", "leaves": "oak_leaves"
  },
  "plantLayers": [
    {"name": "tip grass", "blocks": "short_grass", "chance": 1, "side": "top", "height": [0.82, 1]},
    {"name": "tall grass", "blocks": {"tall_grass": 3, "bush": 1}, "doubleHalf": "bottom", "chance": 0.2, "leafDensity": [0.08, 1]},
    {"name": "grass on top", "blocks": {"short_grass": 3, "bush": 1}, "chance": 0.8, "side": "top", "leafDensity": [0.05, 1]}
  ]
}
```

</details>

Most pictures in the next sections change this tree.

## 5. Simple settings

These scale a finished design without touching its details, and suit quick changes to a built-in tree. They are the
sliders of the **Simple** view and the `simple` section of the JSON.

| Setting | Effect | Picture |
|---|---|---|
| `size` | Everything, evenly | ![](guide-images/simple-size.png) |
| `height` | Trunk length; the crown keeps its width | ![](guide-images/simple-height.png) |
| `crownStart` | How far up the lowest branches are | ![](guide-images/simple-crownStart.png) |
| `crownWidth` | Branch lengths and crown radius | ![](guide-images/simple-crownWidth.png) |
| `trunkThickness` | Trunk only | ![](guide-images/simple-trunkThickness.png) |
| `branchDensity` | Number of final branches | ![](guide-images/simple-branchDensity.png) |
| `branchAngle` | Degrees added to every branch: negative points up | ![](guide-images/simple-branchAngle.png) |
| `droop` | Hanging (positive) or lifted (negative) branches | ![](guide-images/simple-droop.png) |
| `twist` | How much branches wander | ![](guide-images/simple-twist.png) |
| `logBranches` | More branches as logs, fewer as fences | ![](guide-images/simple-logBranches.png) |
| `leafFullness` | Leaf cluster size and density | ![](guide-images/simple-leafFullness.png) |
| `windLean` | A steady lean | ![](guide-images/simple-windLean.png) |
| `sizeVariety` | Replaces `tree.sizeVariance` | see [section 6](#6-whole-tree-and-trunk) |

When you finish a species in the Advanced settings, leave `simple` out, so the numbers in the design are the real ones.

## 6. Whole tree and trunk

### Size

Set the height with the trunk's `length.absolute`. In a tree that forks low, the top is the trunk plus the limbs, so the
trunk is much shorter than the tree: the packs' large white oak grows to about 26 blocks and has a trunk of 6.65.

`tree.maxHeight` cuts off whatever grows above it. It must not touch the tree in normal use, because the cut top looks flat:

![maxHeight 30, 13 and 9](guide-images/tree-maxHeight.png)

`tree.sizeVariance` makes seeds differ in size. 0 (first) and 0.35 (second), seeds 1 to 4:

![No size variance](guide-images/tree-sizeVariance-0.png) ![Size variance 0.35](guide-images/tree-sizeVariance-3.png)

The packs mostly use 0.07 to 0.1 for the largest trees, 0.12 to 0.14 for middle sizes and 0.2 for the smallest. `tree.roll` with `treeVariance` 180 turns every tree
to a random side; nearly every design should have it. `tree.sizeScale` resizes a finished design.

### Trunk thickness

`radius.absolute` is half the thickness. Widths in this picture: 0.3 gives a wall or fence, 0.6 one block, 1.0 and 1.5 two
blocks, 2.5 four blocks.

![Trunk radius 0.3, 0.6, 1.0, 1.5 and 2.5](guide-images/radius-trunk.png)

- Keep trunks slim. A radius of 0.9 to 1.2 gives an even 2x2 trunk by itself; never add extra levels or trunks for that.
- 0.5 to 0.65 suits trees up to about 20 blocks, 0.9 to 1.2 suits 25 to 45.
- For a thin young tree set `shapes.trunkFullRadius` above the trunk's radius. It is then drawn with walls and fences:

![Logs, walls and fences for a thin trunk](guide-images/shapes-trunkFullRadius.png)

`radius.taper` is the thickness along the branch:

![Straight, even, held then narrowed, wide base](guide-images/radius-taper.png)

`[[0, 1], [0.7, 0.9], [1, 0.1]]` looks most natural on a trunk. A curve that drops early makes a pedestal.

### Root flare and roots

`flares.radius` widens the base, as a multiple of the trunk's radius, and fades out over `height` blocks. `lobes` splits it
into ridges.

![Flare radius and lobes](guide-images/flares-radius.png)

`rootLength` adds roots along the ground. `rootHeight` is how high they leave the trunk, and `rootDepth` how far they go
down, which hides the trunk's bottom on slopes.

![Root lengths](guide-images/flares-roots.png)

Too much flare is the most common mistake. These are the usual values in the packs where a trunk
has a flare, with `height` 1.5, `rootHeight` 1, `rootDepth` 2, `pinch` 1.5 and `noise` 0.3. Many designs have none, among them most
trunks under 0.5:

| Trunk radius | `radius` | `lobes` | `rootLength` |
|---|---|---|---|
| below 0.35 | no flare | | |
| 0.35 to 0.5 | 0.15 | 3 | 1.0 |
| 0.5 to 0.8 | 0.15 | 4 | 1.2 |
| 0.8 and more | 0.2 | 5 | 2.0 |

Give `angle` a `treeVariance` of 180 so the roots of each tree point elsewhere.

### Several trunks

On the first level, `generation.count` is the number of trunks and `tree.trunkSpread` how far apart they stand. Give the
trunk a small `orientation.startAngle` (0.02 to 0.07) so they lean apart, and a `branchVariance` on its length. The packs'
`_multi` birches and aspens work this way.

![Trunk spread 0, 3.1 and 7](guide-images/tree-trunkSpread.png)

## 7. Placing branches

`generation` decides where a level's branches sit on their parent.

### Mode

![The six placement modes](guide-images/place-mode.png)

| `mode` | Places | Set | Good for |
|---|---|---|---|
| `phyllotaxy` | Nodes at even steps, in a plant's pattern | `internodeLength`, `phyllotaxy`, `childrenPerNode` | Most boughs and branches |
| `interval` | Groups at even steps | `frequency`, `count`, `spiral` | Boughs with an even spiral |
| `flood` | `count` at random places | `count` | Twigs, stems of a shrub |
| `absolute` | `count` spread evenly | `count` | Leaves, palm fronds |
| `proportional` | `density` for each block of the parent | `density` | Leaves along a long branch |
| `bifurcation` | At the parent's bends | `threshold`, `spacing` | Crooked old limbs |
| `parent` | The trunk at the ground | `count` | First level only |

### Phyllotaxy patterns

![The six patterns](guide-images/place-phyllotaxy.png)

`whorled` rings suit conifer boughs and the fork of a broadleaf tree. `alternate_random` suits broadleaf branches.
`alternate_distichous` gives flat, two-sided sprays, right for conifer branches. Maples and ashes have opposite branches in
nature, but at block size `alternate_random` looks the same.

### Where they start and how close they are

`first` and `last` are shares of the parent. `first` on the boughs sets how much of the trunk is bare:

![first 0.1, 0.35, 0.55 and 0.75](guide-images/place-first.png)

The step between groups (`frequency`, or `internodeLength` for phyllotaxy) is in blocks:

![Steps of 1, 1.6, 3 and 5 blocks](guide-images/place-spacing.png)

Groups are placed from `last` downward to `first`. If the step is longer than the space between them there is one group, near
the tip. That is useful: `first` 0.85 with `internodeLength` 20 gives exactly one fork at the top of the trunk. With `spread`
above 0, a branch can also be pushed past `last` and removed, so for a single fork use `spread` 0 or `clip` false.

`spiral` turns each group. 137.5 spreads branches evenly, seen here from above:

![Spiral 0, 45, 90 and 137.5](guide-images/place-spiral.png)

### Making it less regular

`knockout` removes branches at random. `spread` shifts them along the parent. `rotation` with a `branchVariance` turns them.

![Knockout 0, 0.3 and 0.6](guide-images/place-knockout.png)

`extendParent` adds branches that carry on straight from the parent's tip, so a forked trunk keeps a leader:

![extendParent 0, 1 and 3 on a white oak](guide-images/place-extendParent.png)

`prune` removes branches by the way they point, and `break` snaps them off for an old or storm-damaged tree:

![Pruning](guide-images/prune.png)
![Break chance 0, 0.3 and 0.8](guide-images/break.png)

Use `prune.ground` 1 on low branches so none grow into the soil.

**Other levels as parent.** A level grows on the one before it unless `parent` names another. Palms use this: fronds and
flower stalks both grow on the trunk. `"wood": false` keeps a level invisible, as a guide for leaves or plants only.

## 8. Branch length, angle and bending

### Length

`length.absolute` is in blocks and `length.percentOfParent` a share of the parent. They add up. `min` and `max` limit the
result.

![Boughs of 25%, 55% and 90% of the trunk](guide-images/length-percent.png)

A `profile` on the boughs' length is the simplest way to shape a crown:

![Even, cone, round and vase](guide-images/length-profile.png)

| Crown | Profile |
|---|---|
| Cone (spruce, fir) | `[[0, 1], [1, 0.1]]` |
| Round (maple, apple) | `[[0, 0.3], [0.5, 1], [1, 0.3]]` |
| Vase (elm) | `[[0, 0.2], [1, 1]]` |

### Angle

`orientation.startAngle` is a share of 180°: 0 goes on along the parent, 0.5 is square to it, more points back. On an
upright trunk this is the angle from straight up.

![Start angles 0.1, 0.3, 0.5 and 0.65](guide-images/orient-startAngle.png)

| `startAngle` of the first branches | Trees |
|---|---|
| 0.05 to 0.1 | Silver maple, elm, aspen, birch: long limbs rising from a fork |
| 0.12 to 0.18 | Oaks and beech: a wide spreading fork |
| 0.33 to 0.38 | Junipers, high-mountain pines, pin oak |
| 0.42 to 0.53 | Spruce, fir, pine, hemlock, cedar |

`startRoll` 90 with `alignment` 1 turns the side branches of a level into flat sprays, as on cedars and firs:

![Roll and alignment](guide-images/orient-alignment.png)

### Bending

`shape.gravity` bends a branch down as it grows; negative bends it up. Small numbers matter:

![Gravity -0.06 to 0.4](guide-images/shape-gravity.png)

| `gravity` | Look |
|---|---|
| -0.03 to -0.01 | Reaching up (juniper, maple limbs) |
| 0.04 to 0.1 | Conifer boughs |
| 0.3 to 0.6 | Hanging tips and willow strands |

The profile runs along the branch, so a branch can hang down and turn up again at its tip, as on many spruces:

![Gravity all along, at the base, at the tip, down then up](guide-images/shape-gravityProfile.png)

`curlUp`, `curlOut` and `curlRight` bend toward the parent's direction, away from it, and sideways. They are roughly degrees
**per block**, so 10 is a lot. `ancestor` also pulls toward the parent.

![Curls](guide-images/shape-curl.png)

### Wander

| Setting | Look | Usual values |
|---|---|---|
| `noise.earlyAmount` | Broad curves; changes where the branch goes | 0.03 to 0.05, trunk 0.005 |
| `noise.lateAmount` | Small wobble in blocks; the branch still ends in the same place | 0.15 to 0.4, trunk 0 to 0.1 |

![Growth noise 0, 0.05, 0.15 and 0.3](guide-images/noise-early.png)
![Offset noise 0, 0.3, 1 and jagged](guide-images/noise-late.png)

`zigzag`, `path` (a regular wave) and `jink` (straight pieces with sharp corners) give angular growth. Use `jink` 0.1 to 0.2 on
the limbs of old maples and oaks.

![Zigzag, wave and jink](guide-images/shape-zigzag.png)

`shape.straightness` quiets the noise near a branch's base, and `segmentLength` 0.55 to 0.6 gives smoother curves than the
usual 1.

### Branch thickness

`radius.percentOfParent` 0.5 to 0.7 works for most levels. Add a `max` on the boughs so a thick trunk does not grow
thick boughs: 0.23 to 0.3 for slim broadleaf trees, 0.45 for conifers. Set a `min` (0.04 to 0.06) so twigs do not vanish.

## 9. Crown shape

Branch lengths alone can shape a crown. For a firm outline, set `shapeControl.style` to `envelope`. `radius` is then the crown's
radius in blocks from `crownBase` (0) to the top (1):

![No envelope, cone, dome, column and vase](guide-images/crown-radius.png)

| Crown | `radius` |
|---|---|
| Cone | `[[0, 14], [0.5, 8], [1, 1]]` |
| Dome | `[[0, 8], [0.4, 15], [0.8, 11], [1, 2]]` |
| Column | `[[0, 5], [0.9, 5], [1, 2]]` |
| Vase | `[[0, 2], [0.5, 8], [0.85, 16], [1, 8]]` |

An envelope only cuts; it cannot make short branches longer. If the crown is smaller than the envelope, make the branches
longer.

- `action`: `stop` cuts branches at the edge, `scaleLength` shortens them beforehand. `steer` turns branches along the edge.
  Keep it at 0.3 or less, because at 1 the crown becomes a basket:

![stop, scaleLength and steer 1](guide-images/crown-action.png)

- `lumpiness` (0.2 to 0.35 for an oak) makes several rounded masses. `lumpSize` is their width.

![Lumpiness 0, 0.3, 0.7 and smaller lumps](guide-images/crown-lumpiness.png)

- `levels[].length.crownReach` below 1 stops the big limbs short of the edge, so twigs and leaves form it.

![Crown reach 1, 0.7 and 0.4](guide-images/crown-reach.png)

- `levels[].length.stopShapeControl` lets a level ignore the envelope, for hanging strands.

**When to use it:** conifers, pin oak and other firm outlines. Most of the packs' forking broadleaf trees do without, which
gives a looser, more natural crown.

## 10. Sun, wind and other forces

Each force in `forces` has a `name`, a `type` and a `strength`. Every level feels it fully unless
`levels[].forces.<name>` gives another share.

![Direction down, sideways, and on branches only](guide-images/force-types.png)

| `type` | Does | Needs |
|---|---|---|
| `attractor` | Pulls toward a point | `position` |
| `wind` | Pushes sideways, more with height and on thin branches, with gusts | `vector` |
| `direction` | Pushes one way everywhere | `vector` |
| `curl` | Swirls around an axis | `vector` |

**Sun.** An attractor high above the tree, named `sun` so the editor, the plugin and `--sun` can find it. 0.01 to 0.03 lifts branch
tips. Off to one side, it makes a tree at the edge of a wood:

![No sun, 0.03, 0.1 and to one side](guide-images/force-sun.png)

**Wind.** 0.02 is a breeze, 0.04 windy, 0.08 a gale:

![Wind 0, 0.03, 0.08 and 0.15](guide-images/force-wind.png)

Leave wind out of a design you will use on a whole map, because the plugin has its own wind. Keep it for a species that always
leans, such as shore pine.

**Curl**, seen from above:

![Curl 0, 0.05 and 0.15](guide-images/force-curl.png)

```json
{
  "forces": [
    {"name": "sun", "type": "attractor", "position": [0, 60, 0], "strength": 0.02},
    {"name": "wind", "type": "wind", "vector": [1, 0, 0], "strength": 0.03, "directionVariance": 30}
  ]
}
```

## 11. Leaves

Each entry of `leaves` puts clusters on one level (`parent`), using the same `generation` settings as branches. Density is
`strength` at a cluster's center and falls to 0 at its edge.

![Leaves on twigs, on branches, on both](guide-images/leaves-parent.png)

Put leaves on the last level, and thinner ones on the level before it to fill the inside. In the editor, **Leaf view >
Colors** shows which level each part of the foliage comes from.

![Leaf density colored by level](guide-images/leaf-levels.png)

**`size`**: cluster radius in blocks.

![Leaf size 1, 1.5, 2 and 3](guide-images/leaves-size.png)

**`strength`**: density at the center. If it is below `leafBlockDensity`, single clusters give no blocks.

![Leaf strength 0.5 to 1](guide-images/leaves-strength.png)

**`scale`**: flat clusters (`y` 0.28 to 0.45) give layers with gaps between them. Round ones give solid balls.

![Flat, medium, round and tall clusters](guide-images/leaves-scale.png)

`y` runs along the cluster's stretch axis. That is the branch's direction until `skyInfluence` turns it toward the sky, so
use `skyInfluence` 0.85 for flat, level conifer foliage.

**`falloff`**: low keeps clusters solid to the edge, high shrinks them.

![Falloff 0.4, 1.4 and 3](guide-images/leaves-falloff.png)

**`noiseStrength`** and **`noiseScale`** break the foliage up:

![Leaf noise](guide-images/leaves-noise.png)

**`fold`** moves clusters above (1) or below (-1) the branch by `reach`. Negative suits drooping conifer sprays:

![Fold -1, 0 and 1](guide-images/leaves-fold.png)

**`shadePruning`** hollows clusters out (`interior`) or keeps only the middle (`exterior`):

![Shade pruning](guide-images/leaves-shadePruning.png)

`envelopeEdge` fades foliage near the crown envelope. Set it to 0 in a design without one.

## 12. Turning the tree into blocks

These are the `shapes` settings, on the **Voxelizer** page.

### How many leaf blocks

`leafBlockDensity` is the most important one. **Higher means fewer leaf blocks**, and 0 means none at all:

![leafBlockDensity 0, 0.3, 0.6, 0.8 and 0.95](guide-images/shapes-leafBlockDensity.png)

The packs use 0.5 to 0.9, most often about 0.7. Airy trees such as larch go up to 0.98. Change this before you change
`leaves[].size`.

### Logs, walls and fences

A branch with at least `fullRadius` is drawn as logs, at least `wallRadius` as walls, and thinner as fences.

![fullRadius 0.2, 0.35 and 0.6](guide-images/shapes-fullRadius.png)
![wallRadius 0.1, 0.18 and 0.35](guide-images/shapes-wallRadius.png)

These settings do not change how thick a branch is. If boughs look too heavy, lower the level's `radius` or raise
`fullRadius`.

### Fewer or more fences

`thinCoverage` is the share of thin wood that is drawn:

![thinCoverage 0.3, 0.6 and 1](guide-images/shapes-thinCoverage.png)

Gates break up straight runs of fence. `gateChance` places closed gates, `openGateChance` open gates at forks:

![Gates](guide-images/shapes-gates.png)

`fineBranchChance` hints at branches too fine to draw, and `fineGateChance` is the share of those hints drawn as gates. The
difference is small.

If you see too many fences, lower `leafBlockDensity` first so leaves cover them, then `thinCoverage`, `fineBranchChance`,
`fineGateChance` and `gateChance`.

### Twigs and bare ends

`impliedRadius` turns ends thinner than this into leaves:

![impliedRadius 0, 0.08 and 0.15, without other leaves](guide-images/shapes-impliedRadius.png)

`tipCanopyDensity` (0.12 to 0.4) and `trimToCanopy` cut wood that sticks out of the foliage:

![Tips kept and trimmed](guide-images/shapes-trim.png)

### Smooth trunks

`smoothTrunk` and `smoothRoots` use stairs, slabs, walls and fences on the surface:

![Not smoothed, smoothed, smoothed without walls and fences](guide-images/shapes-smooth.png)

`smoothStairDepth`, `smoothSlabDepth`, `smoothWallDepth` and `smoothFenceDepth` say how deep into the trunk each may cut. 0 turns
that block off. Set `smoothFenceDepth` to 0 and `smoothWallDepth` to 0.08 or 0 when loose posts show beside the trunk.

### Roughness and knots

`voxelRandomness` (0.4 to 0.5) makes thickness limits and tips irregular. `buttonChance` adds knots on the trunk,
and `buttonSpacing` keeps them apart.

![voxelRandomness 0, 0.5 and 1](guide-images/shapes-voxelRandomness.png)
![No buttons, chance 0.5, and chance 1 with spacing 1](guide-images/shapes-buttons.png)

`deadBushChance` puts dead bushes or saplings where fences crowd together. The packs mostly turn it off (0).

## 13. Choosing blocks

| Setting | Used for |
|---|---|
| `log` | Thick wood |
| `junction`, `cutEnd` | Forks and broken ends; both follow `log` |
| `planks`, `stairs`, `slab` | Smoothing the trunk; `stairs` and `slab` follow `planks` |
| `wall` | Middle branches |
| `fence`, `gate` | Thin branches |
| `leaves` | Leaf blocks |
| `button`, `sapling`, `deadBush` | Small details |

![Oak, birch, dark oak and cherry blocks on the same tree](guide-images/blocks-palettes.png)

- **Choose by color, not by name.** Compare with a photo of the bark. `andesite` is a good grey oak bark, and `acacia_wood` a
  better cedar bark than any cedar-like name. The MCP tool `block_colors` gives the real colors.
- **All wood should read as one color.** The usual fault is a brown fence on a grey trunk.
- `oak_wood` has bark on all six sides and `oak_log` shows rings at its ends. Prefer `_wood`.
- Set `button`, `wall` or others to `"off"` when they get in the way.

Sets that match, taken from the packs:

| Bark | `log` | `wall` | `fence` | Used for |
|---|---|---|---|---|
| Pale grey | `andesite` | `andesite_wall` | `poplar_fence` | White oak, beech, red maple |
| Grey-brown | `acacia_wood` | `tuff_wall` | `poplar_fence` or `spruce_fence` | Sugar maple, elm, redcedar, white spruce |
| Brown | `spruce_wood` | `mud_brick_wall` | `spruce_fence` | Douglas-fir, crab apple |
| Dark brown | `dark_oak_wood` | `cobbled_deepslate_wall` | `dark_oak_fence` | Black oak, black cherry, walnut |
| Reddish | `mangrove_wood` | `granite_wall` | `mangrove_fence` | Sassafras, cherries, juniper |
| Orange-brown | `oak_log` | `mud_brick_wall` | `oak_fence` | White pine, larch |
| White | `birch_log`, some `stripped_birch_log` | `diorite_wall` | `birch_fence` | Paper birch |
| Cream | `stripped_pale_oak_wood`, some `diorite` | `diorite_wall` | `pale_oak_fence` | Aspen |

Some of these blocks exist only in recent Minecraft versions, the poplar ones among them. Check with `list_blocks`, or watch for
the warning when you load the design.

### Mixing

![One block, weights, noise with clumps of 2 and 6, height bands](guide-images/blocks-rules.png)

Plain weights mix block by block. `noise` mixes in patches about `clump` blocks wide. `height` uses bands from the bottom to the top
of the tree; the last band has no `below`. `level` uses the branch level:

![Trunk and branches in different blocks](guide-images/blocks-level.png)

```json
{
  "blocks": {
    "log": {"rule": "noise", "clump": 2, "blocks": {"birch_log": 6, "stripped_birch_log": 1}},
    "fence": {"rule": "height", "bands": [{"below": 0.68, "block": "mangrove_fence"}, {"block": "warped_fence"}]},
    "leaves": {"oak_leaves": 3, "flowering_azalea_leaves": 1},
    "junction": {"rule": "level", "levels": {"trunk": "birch_wood"}, "other": "stripped_birch_wood"}
  }
}
```

Height bands suit pines whose bark turns orange higher up. Noise suits birch, aspen and flaking bark.

## 14. Plant layers

Plant layers put small plants on and in the crown. They matter more than any other setting for a natural look. Layers are tried
**in order, and the first one that takes a spot keeps it**, so put rare plants before common ones.

**Where: `side`**

![No plants, top, underside, outer, inner and any](guide-images/plants-side.png)

`top` is on top of foliage. `underside` is for hanging plants, and `underPlants` also hangs them below other plants. `outer` and `inner` go by distance from the trunk.
`onTallPlant` stands on another tall plant. With `any` and `outer`, plants also fill the air around the trunk, so raise the lowest
`leafDensity` above 0.

**How thick the foliage must be: `leafDensity`**

![leafDensity from 0, from 0.01 to 0.2, and from 0.4](guide-images/plants-density.png)

**How many: `chance`**, and `clumpSize` to group them:

![Chance 0.2, 0.5, 1, and in clumps](guide-images/plants-chance.png)

**Two-block plants: `doubleHalf`.** The packs always use the `bottom` half of `tall_grass`, and mostly
the `bottom` of `large_fern`, because a lower half fills its block without a thin top sticking out:

![Both halves, bottom only, top only](guide-images/plants-half.png)

`height` limits a layer to part of the tree, `nearBranch` and `nearDistance` to one branch level, and `treeChance` gives the layer to
only some trees. `onTop` stacks a second block on each plant.

### Layers that work

**Broadleaf trees** use grass:

```json
{
  "plantLayers": [
    {"name": "tip grass", "blocks": "short_grass", "chance": 1, "side": "top", "height": [0.82, 1]},
    {"name": "tall grass", "blocks": {"tall_grass": 3, "bush": 1}, "doubleHalf": "bottom", "chance": 0.2, "leafDensity": [0.08, 1]},
    {"name": "grass on top", "blocks": {"short_grass": 3, "bush": 1}, "chance": 0.8, "side": "top", "leafDensity": [0.05, 1]}
  ]
}
```

**Conifers** use ferns. The first layer finishes the pointed top:

```json
{
  "plantLayers": [
    {"name": "tip ferns", "blocks": "fern", "chance": 1, "side": "top", "height": [0.8, 1]},
    {"name": "large ferns", "blocks": "large_fern", "doubleHalf": "bottom", "chance": 0.2, "leafDensity": [0.05, 1]},
    {"name": "ferns on top", "blocks": "fern", "chance": 0.85, "side": "top", "leafDensity": [0.05, 1]}
  ]
}
```

**Extras**, placed before the grass:

![Berries, white blossom, hanging vines and big leaves](guide-images/plants-ideas.png)

| For | Layer |
|---|---|
| Berries | `sweet_berry_bush[age=3]`, side `top`, chance 0.1 to 0.5 |
| White blossom | `azure_bluet`, side `top` |
| Hanging foliage | `cave_vines[berries=false]`, side `underside`, chance 0.15 |
| Very large leaves | `big_dripleaf` in all four facings, side `top`, chance 0.35 |
| Willow strands | `tall_grass`, `doubleHalf` `bottom`, `nearBranch` the strand level, `nearDistance` 0 |

Keep flowers modest. A chance of 0.1 already shows from far away.

### Vine and carpet foliage

`vine` in a plant layer is foliage: thin sheets on the open sides of the crown, which let light through. Where the leaf density is low
a vine has a single sheet, and where it is high it has more. For strands that hang down, use
the [vines decorator](#16-decorators) instead. Raise `leafBlockDensity` to about 0.9 to leave room for them.

Moss carpets are thin flat leaves. They lie on any block, plants included, but not in the air, so put them after the plants:

```json
{
  "plantLayers": [
    {"name": "vines", "blocks": "vine", "chance": 0.75, "leafDensity": [0.02, 1]},
    {"name": "bushes", "blocks": {"bush": 2, "fern": 1}, "chance": 0.5, "leafDensity": [0.02, 1]},
    {"name": "carpet", "blocks": "moss_carpet", "side": "top", "chance": 0.35, "leafDensity": [0.02, 1]}
  ]
}
```

### Taper

Let the plants get smaller as the leaf density drops. Leaf blocks stay where it is above `leafBlockDensity`, and each layer takes the
next, thinner range:

![The built-in oak, and the same oak with a taper](guide-images/plants-taper.png)

```json
{
  "shapes": {"leafBlockDensity": 0.6},
  "plantLayers": [
    {"name": "bushes", "blocks": "bush", "chance": 0.8, "leafDensity": [0.25, 0.7]},
    {"name": "roots", "blocks": "hanging_roots", "side": "underPlants", "chance": 0.6, "leafDensity": [0.02, 0.35]}
  ]
}
```

Let the ranges overlap a little, so no clean line shows between them.

## 15. Biome colors

Minecraft tints grass and most leaves by biome. `tree.biome` sets the biome of the tree's crown when it is placed, so the tree
keeps its color anywhere on the map. The previews show the tint. A design without a biome previews as plains.

![One tree in eight biomes](guide-images/biome-oak.png)

**Which blocks change**

| Tinted by the biome | Always the same color |
|---|---|
| `oak_leaves`, `dark_oak_leaves`, `jungle_leaves`, `acacia_leaves`, `mangrove_leaves`, `vine` | `spruce_leaves`, `birch_leaves` (own green) |
| `short_grass`, `tall_grass`, `fern`, `large_fern`, `bush` | `azalea_leaves`, `cherry_leaves`, `pale_oak_leaves`, flowers |

![The leaf blocks in the badlands biome](guide-images/biome-leaves.png)

So on a spruce the biome changes only the ferns. Choose a biome whose grass is close to the leaf block, or the two colors
will separate.

**Colors to choose from** (grass / leaves):

| Look | Biome | Grass | Leaves |
|---|---|---|---|
| Neutral green | `plains` | `#91BD59` | `#77AB2F` |
| Fresh green | `forest`, `flower_forest` | `#79C05B` | `#58AE31` |
| Soft green | `birch_forest` | `#88BB67` | `#6BA941` |
| Cool green | `meadow` | `#83BB6E` | `#64A949` |
| Very bright green | `jungle` | `#59C93C` | `#30BB0B` |
| Yellow-green | `stony_peaks` | `#9BBD4B` | `#82AC1E` |
| Pale lime | `cherry_grove` | `#B6DB61` | `#B6DB61` |
| Dark green | `dark_forest` | `#507A32` | `#58AE31` |
| Blue-green | `taiga` | `#86B783` | `#68A464` |
| Grey-green | `windswept_hills` | `#8AB689` | `#6DA36B` |
| Cold blue-green | `snowy_plains` | `#80B497` | `#60A17B` |
| Olive | `swamp` | `#6A7039` | `#6A7039` |
| Dry yellow | `savanna` | `#BFB755` | `#AEA42A` |
| Brown | `badlands` | `#90814D` | `#9E814D` |
| Grey | `pale_garden` | `#778272` | `#878D76` |

In the editor, the **Biome** page shows these as dots on the color map: the left half of a dot is grass, the right half leaves.

Notes:

- Autumn: use `savanna` or `badlands` with a tinted leaf block, or mix in colored leaf blocks.
- Biomes are stored for 4x4x4 blocks at a time, so the ground and plants next to a trunk can change color too.
- This needs Minecraft 1.18 or later. On older maps the biome is simply not used.
- The plugin's **Keep the world's biomes** turns it off for a whole layer.

## 16. Decorators

Decorators add detail to a finished tree. **Each one is off until you write `"enabled": true`**, even if its other settings are there.

**Pinecones** hang on foliage of conifers. The packs mostly use a chance of 0.2. `minLevel` 2 keeps them off the trunk and boughs, and
`undersideShare` sets how many hang below instead of at the side. They are small and mostly out of sight from above. Plant
layers are left out here to show them:

![Pinecones off, 0.1 and 0.4](guide-images/deco-pinecones.png)

**Vines** hang in strands below leaves and logs:

![Vines](guide-images/deco-vines.png)

**Moss** replaces log blocks, more in the shade and, with `upward`, more on surfaces open to the sky:

![Moss amount 0.1, 0.3, 0.6 and larger patches](guide-images/deco-moss.png)

**Fungus** grows on full side faces of logs and the backs of stairs. `trees` is the share of trees that have any, and `amount` how
much those trees have. 0.06 is a natural amount:

![Fungus amount 0.06, 0.15 and 0.4](guide-images/deco-fungus.png)

**Lichen** also grows on top faces. The blocks must be ones that cling to a surface: dead coral wall fans, `glow_lichen`,
`resin_clump` and similar.

![Dead tube coral, glow lichen, mixed dead corals](guide-images/deco-lichen.png)

```json
{
  "decorators": {
    "pinecones": {"enabled": true, "chance": 0.15},
    "vines": {"enabled": true, "chance": 0.04, "maxLength": 3},
    "moss": {"enabled": true, "amount": 0.3, "shade": 0.7, "upward": 0.7},
    "fungus": {"enabled": true, "trees": 0.3, "amount": 0.06},
    "lichen": {"enabled": true, "amount": 0.12, "blocks": {"dead_tube_coral_wall_fan": 2, "glow_lichen": 1}}
  }
}
```

- `shade` 1 follows light closely and 0 ignores it. `patchSize` is the width of a patch. `height` limits it to part of the tree.
- Survival and Conquest Reforged trees get no moss, fungus or lichen, and bushes have no decorators.
- `shelf_mushroom` needs Minecraft 26.3 or later.
- In the plugin, a layer can use each design's setting, none, or one setting for all its trees. For fungus and lichen it also sets the
  percentage of trees that have any.

## 17. Survival-friendly trees

`shapes.mode` `survival` builds the same tree from only logs, six-sided wood and leaves. Every leaf stays within 6 steps of a log,
so nothing decays until the tree is chopped.

![Advanced, survival, and survival with fewer and more branches](guide-images/survival.png)

Without fences every branch becomes logs, so survival has its own settings in `survival.shapes`:

| Setting | Use |
|---|---|
| `branchDensity` | How many branches to keep. 0.15 to 0.5 for most, up to 1 for open maples |
| `leafBlockDensity` | Usually lower than in Advanced: 0.05 to 0.6 |
| `impliedLeafStrength` 0.9, `impliedRadius` 0.05 to 0.2 | Turn twigs into leaves |
| `trimToCanopy` true | No bare log ends |

`survival.blocks` can change `log`, `junction`, `cutEnd` and `leaves`. Only logs, wood and normal leaves are allowed, and anything else in the design
is replaced by oak logs. A design with `andesite` bark needs a real log here:

```json
{
  "survival": {
    "shapes": {"branchDensity": 0.3, "leafBlockDensity": 0.3, "trimToCanopy": true, "impliedLeafStrength": 0.9, "impliedRadius": 0.2},
    "blocks": {"log": "pale_oak_wood"}
  }
}
```

You can keep `mode` on `advanced` in the design. The plugin's **Survival-friendly** option then uses these settings.

## 18. Species recipes

Nearly every tree in the two example packs is one of these kinds. Start from the recipe for the kind
your species belongs to, then change the numbers.

![Wireframes of a fir, redcedar, ponderosa pine and jack pine](guide-images/wire-conifer.png)
![Wireframes of a bigleaf maple, white oak, white elm, pin oak and vine maple](guide-images/wire-broadleaf.png)

The four recipes below, on one seed. Each one replaces parts of the [tutorial design](#4-tutorial-a-tree-from-nothing); everything
it does not mention stays.

![Conifer, forking broadleaf, oak and shrubby tree](guide-images/recipes.png)

### 18.1 Conifers with one leader

Spruce, fir, pine, hemlock, larch, cedar. One straight trunk to the top, rings of boughs, an envelope for the outline, ferns
instead of grass.

```json
{
  "tree": {"maxHeight": 30, "sizeVariance": 0.1, "roll": {"base": 0, "treeVariance": 180}, "biome": "minecraft:taiga"},
  "shapeControl": {"style": "envelope", "crownBase": 3, "radius": [[0, 5], [0.2, 5.5], [0.6, 3.5], [0.9, 1.5], [1, 0.7]]},
  "levels": [
    {
      "name": "trunk", "segmentLength": 0.6,
      "length": {"absolute": 20},
      "radius": {"absolute": 0.6, "taper": [[0, 1], [0.6, 0.7], [1, 0.08]]}
    },
    {
      "name": "bough", "segmentLength": 0.55,
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "whorled", "childrenPerNode": 3, "first": 0.14, "last": 0.985,
        "internodeLength": {"base": 1.8, "treeVariance": 0.25}, "spread": 0.6, "spiral": 41, "knockout": 0.16},
      "length": {"percentOfParent": {"base": 0.3, "branchVariance": 0.05, "profile": [[0, 0.9], [0.2, 1], [0.6, 0.65], [1, 0.1]]}, "min": 1.2},
      "orientation": {"startAngle": {"base": 0.45, "branchVariance": 0.05}},
      "shape": {"gravity": {"base": 0.07, "branchVariance": 0.02}},
      "noise": {"earlyAmount": 0.03, "lateAmount": 0.2},
      "prune": {"ground": 1},
      "radius": {"percentOfParent": 0.22, "min": 0.06, "max": 0.45}
    },
    {
      "name": "branch",
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "alternate_distichous", "first": 0.14, "internodeLength": 1.05, "spread": 0.2, "knockout": 0.1},
      "length": {"percentOfParent": {"base": 0.36, "branchVariance": 0.06, "profile": [[0, 1], [0.35, 0.9], [1, 0.2]]}, "min": 1, "max": 4.2},
      "orientation": {"startAngle": 0.3, "startRoll": 90, "alignment": 1},
      "shape": {"gravity": 0.07},
      "radius": {"percentOfParent": 0.5, "min": 0.04, "max": 0.18}
    }
  ],
  "leaves": [
    {"parent": "trunk", "generation": {"mode": "proportional", "density": 1, "first": 0.74}, "size": 1.25, "strength": 0.76, "falloff": 1.2, "noiseScale": 2.2, "envelopeEdge": 0.4},
    {"parent": "bough", "generation": {"mode": "proportional", "density": 0.9, "first": 0.14}, "size": {"base": 2, "branchVariance": 0.25},
      "scale": {"x": 1.2, "y": 0.62, "z": 1.2}, "skyInfluence": 0.85, "strength": 0.9, "falloff": 1, "noiseScale": 2.2, "envelopeEdge": 0.8},
    {"parent": "branch", "generation": {"mode": "proportional", "density": 1, "first": 0.12}, "size": {"base": 1.8, "branchVariance": 0.2},
      "scale": {"x": 1.2, "y": 0.65, "z": 1.2}, "skyInfluence": 0.85, "strength": 0.88, "falloff": 1, "noiseScale": 2, "envelopeEdge": 0.8}
  ],
  "blocks": {"log": "spruce_wood", "planks": "spruce_planks", "wall": "mud_brick_wall", "fence": "spruce_fence", "gate": "spruce_fence_gate", "button": "off", "leaves": "spruce_leaves"},
  "plantLayers": [
    {"name": "tip ferns", "blocks": "fern", "chance": 1, "side": "top", "height": [0.8, 1]},
    {"name": "large ferns", "blocks": "large_fern", "doubleHalf": "bottom", "chance": 0.2, "leafDensity": [0.05, 1]},
    {"name": "ferns on top", "blocks": "fern", "chance": 0.85, "side": "top", "leafDensity": [0.05, 1]}
  ]
}
```

What tells the conifers apart, from the packs:

| Tree | Bough `first` | Step | `startAngle` | `gravity` | Also |
|---|---|---|---|---|---|
| Fir, spruce | 0.14 | 1.8 | 0.45 | 0.07 | Narrow cone almost to the ground |
| Hemlock, Douglas-fir | 0.3 | 1.75 | 0.53 | 0.055 | Boughs droop, bare lower trunk |
| Pine | 0.24 to 0.3 | 1.45 to 1.75 | 0.45 | 0.04 | More bare trunk, tips turned up (`profile` ending below 0) |
| Redcedar, white and yellow cedar | 0.18 to 0.25 | 1.75 | 0.53 | 0.07 to 0.1 | Wide base, flat sprays, long hanging tips |
| Larch | 0.22 to 0.25 | | 0.45 | 0.04 | `leafBlockDensity` 0.76 to 0.98 for thin foliage |
| Juniper, red cedar | 0.2 | | 0.33 | -0.03 | Boughs half the trunk's length, dense, pointing up |
| Limber and whitebark pine | 0.08 | | 0.36 | -0.02 | 4 boughs in a ring, no envelope, broad and bushy |
| Yew | 0.2 | 0.5 | 0.45 | 0.1 | 1 bough at a time |

![Fir, spruces, hemlock, redcedar and larch](guide-images/species-conifers.png)
![Pines](guide-images/species-pines.png)

- **Jack pine and pitch pine** are ragged: `startAngle` 0.42 to 0.48, `knockout` 0.28, a strong `branchVariance` on bough length, and an
  envelope whose radius goes in and out: `[[0, 1.9], [0.18, 3.9], [0.38, 1.7], [0.6, 3.7], [0.78, 1.6], [0.9, 2.5], [1, 0.7]]`.
- **Black spruce** is so narrow that the pack's M size has only a trunk. Five flat leaf clusters sit directly on it, and `large_fern` layers fill
  the gaps. Use this for any thin spire.
- **Pines with bright upper bark** use a height rule on `log`.

### 18.2 Forking broadleaf trees

Maple, birch, aspen, poplar, alder, elm, basswood, tulip tree. The trunk ends about a third to half way up and splits into **about 3 long, nearly
upright limbs**. A single straight pole to the top is the most common mistake with these trees.

```json
{
  "levels": [
    {
      "name": "trunk",
      "length": {"absolute": {"base": 8, "treeVariance": 0.6}},
      "noise": {"earlyAmount": 0.004, "lateAmount": 0.03},
      "radius": {"absolute": 0.55, "taper": [[0, 1], [0.6, 0.85], [0.8, 0.6], [1, 0.4]]},
      "flares": {"radius": 0.15, "height": 1.5, "pinch": 1.5, "lobes": 4, "noise": 0.3, "rootLength": 1.2, "rootHeight": 1, "angle": {"base": 0, "treeVariance": 180}}
    },
    {
      "name": "bough",
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "whorled", "childrenPerNode": 3, "first": 0.85, "internodeLength": 0.88, "spiral": 47, "spread": 0.1},
      "length": {"absolute": {"base": 11, "treeVariance": 0.5, "branchVariance": 1.2, "profile": [[0, 0.75], [1, 1]]}},
      "orientation": {"startAngle": {"base": 0.09, "branchVariance": 0.035, "profile": [[0, 1.8], [1, 1]]}},
      "shape": {"gravity": -0.01, "curlUp": 0.2},
      "noise": {"earlyAmount": 0.035, "lateAmount": 0.25},
      "jink": {"amount": 0.16, "segments": 5},
      "radius": {"percentOfParent": 0.72, "taper": [[0, 1], [0.55, 0.52], [1, 0.14]], "min": 0.06, "max": 0.3}
    },
    {
      "name": "branch",
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "alternate_random", "first": 0.2, "internodeLength": {"base": 1.4, "branchVariance": 0.3}, "spread": 0.3},
      "length": {"percentOfParent": {"base": 0.5, "branchVariance": 0.1, "profile": [[0, 1], [0.6, 0.8], [1, 0.42]]}, "min": 1.4},
      "orientation": {"startAngle": {"base": 0.28, "branchVariance": 0.05}},
      "radius": {"percentOfParent": 0.58, "min": 0.05}
    },
    {
      "name": "twig",
      "generation": {"mode": "flood", "count": {"base": 2.5, "branchVariance": 0.5}, "first": 0.25},
      "length": {"percentOfParent": 0.46, "min": 0.8, "max": 4},
      "orientation": {"startAngle": {"base": 0.38, "branchVariance": 0.06}},
      "radius": {"percentOfParent": 0.58, "min": 0.04}
    }
  ],
  "blocks": {"log": "acacia_wood", "planks": "tuff", "wall": "tuff_wall", "fence": "poplar_fence", "gate": "poplar_fence_gate", "button": "off", "leaves": "oak_leaves"}
}
```

| Tree | Change |
|---|---|
| Silver maple, elm | `startAngle` 0.054: tall and narrow at first, then arching over |
| Birch, aspen | Limbs only about 60% of the trunk's length (birch), white bark mix, finer leaves; use several trunks for clumps |
| Bigleaf maple | `big_dripleaf` layer first, wood mixed with `moss_block`, moss and vines |
| Cottonwood, large willow | Boughs from `first` 0.18 to 0.25 with several rings, `gravity` 0.02 |
| Locust | Sparse foliage, `azalea_leaves` mixed with `acacia_leaves` |

![Birch, aspen, alder, tulip tree, arbutus](guide-images/species-slender.png)

### 18.3 Oaks, beech, ash and hickory

A short trunk, one ring of 4 to 6 limbs, and **five levels** for a full, heavy crown. The limb angle decides which one it is.

```json
{
  "levels": [
    {
      "name": "trunk", "segmentLength": 0.6,
      "length": {"absolute": 5},
      "noise": {"earlyAmount": 0.005, "lateAmount": 0.03},
      "radius": {"absolute": 0.6, "taper": [[0, 1], [0.7, 0.95], [1, 0.85]]}
    },
    {
      "name": "limb", "segmentLength": 0.6,
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "whorled", "childrenPerNode": 5, "first": 0.85, "internodeLength": 20, "extendParent": 1},
      "length": {"absolute": {"base": 9, "branchVariance": 1}},
      "orientation": {"startAngle": {"base": 0.16, "branchVariance": 0.035}},
      "shape": {"curlUp": 0.1},
      "noise": {"earlyAmount": 0.03, "lateAmount": 0.17},
      "radius": {"absolute": 0.38, "taper": [[0, 1], [0.35, 0.62], [1, 0.25]]}
    },
    {
      "name": "bough", "segmentLength": 0.55,
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "alternate_random", "first": 0.2, "internodeLength": 2.4, "spread": 0.2},
      "length": {"absolute": {"base": 5, "branchVariance": 0.7}},
      "orientation": {"startAngle": {"base": 0.255, "branchVariance": 0.05}},
      "shape": {"gravity": 0.02, "curlUp": 0.1},
      "noise": {"earlyAmount": 0.03, "lateAmount": 0.22},
      "radius": {"percentOfParent": 0.5, "min": 0.06, "max": 0.23}
    },
    {
      "name": "branch",
      "generation": {"mode": "phyllotaxy", "phyllotaxy": "alternate_random", "first": 0.25, "internodeLength": {"base": 1.1, "branchVariance": 0.25}, "spread": 0.3},
      "length": {"percentOfParent": {"base": 0.45, "branchVariance": 0.1, "profile": [[0, 1], [1, 0.45]]}, "min": 0.8, "max": 4},
      "orientation": {"startAngle": {"base": 0.28, "branchVariance": 0.05}},
      "shape": {"gravity": 0.05},
      "radius": {"percentOfParent": 0.55, "min": 0.04, "max": 0.15}
    },
    {
      "name": "twig",
      "generation": {"mode": "flood", "count": {"base": 2.5, "branchVariance": 0.6}, "first": 0.2},
      "length": {"percentOfParent": 0.5, "min": 0.6, "max": 1.6},
      "orientation": {"startAngle": 0.3},
      "radius": {"percentOfParent": 0.6, "min": 0.025, "max": 0.04}
    }
  ],
  "blocks": {"log": "andesite", "planks": "poplar_planks", "wall": "andesite_wall", "fence": "poplar_fence", "gate": "poplar_fence_gate", "button": "off", "leaves": "oak_leaves", "stairs": "andesite_stairs", "slab": "andesite_slab"}
}
```

| Tree (M size) | Limbs | `startAngle` |
|---|---|---|
| Bur oak | 6 | 0.178 |
| White oak | 6 | 0.16 |
| Shumard, swamp white, red oak | 5 | 0.134 to 0.142 |
| Black oak, chinquapin oak, beech | 5 | 0.122 to 0.126 |
| Ashes, black cherry | 4 | 0.09 to 0.106 |
| Hickories | 4 | 0.088 to 0.11 |

**Pin oak is different.** It has a trunk to the top, rings of 3 boughs from `first` 0.22 at 0.38 with `gravity` 0.09, and a cone envelope, like a conifer
with oak leaves.

![Maples, oaks, beech, elm, pin oak](guide-images/species-broadleaf.png)

### 18.4 Shrubby small trees

Vine maple, serviceberry, sumac, pawpaw, small willows. Almost no trunk (0.3 to 1.4 blocks) and 4 to 6 stems from the ground.

```json
{
  "levels": [
    {
      "name": "trunk",
      "length": {"absolute": 0.7},
      "radius": {"absolute": 0.3, "taper": [[0, 1], [1, 0.3]]}
    },
    {
      "name": "bough",
      "generation": {"mode": "flood", "count": {"base": 5, "treeVariance": 1}, "first": 0.1},
      "length": {"absolute": {"base": 6, "treeVariance": 0.5, "branchVariance": 0.8}},
      "orientation": {"startAngle": {"base": 0.19, "branchVariance": 0.09}},
      "shape": {"gravity": {"base": 0.01, "branchVariance": 0.03}},
      "noise": {"earlyAmount": 0.12, "lateAmount": 0.3},
      "prune": {"ground": 1},
      "radius": {"absolute": 0.28, "taper": [[0, 1], [0.6, 0.7], [1, 0.25]]}
    },
    {
      "name": "branch",
      "generation": {"mode": "phyllotaxy", "first": 0.35, "internodeLength": {"base": 1.05, "branchVariance": 0.18}, "spread": 0.2, "knockout": 0.1},
      "length": {"percentOfParent": {"base": 0.36, "branchVariance": 0.06}, "min": 1, "max": 4.2},
      "orientation": {"startAngle": 0.27, "startRoll": 90, "alignment": 1},
      "shape": {"gravity": 0.14},
      "prune": {"ground": 1},
      "radius": {"percentOfParent": 0.5, "min": 0.04, "max": 0.18}
    },
    {
      "name": "twig",
      "generation": {"mode": "flood", "count": 2, "first": 0.28},
      "length": {"percentOfParent": 0.48, "min": 0.7, "max": 1.9},
      "orientation": {"startAngle": 0.4},
      "prune": {"ground": 1},
      "radius": {"percentOfParent": 0.6, "min": 0.03, "max": 0.07}
    }
  ],
  "shapes": {"trunkFullRadius": 1.2, "wallRadius": 0.18, "fullRadius": 0.35, "leafBlockDensity": 0.8, "thinCoverage": 0.5, "impliedRadius": 0.042, "deadBushChance": 0, "voxelRandomness": 0.4},
  "blocks": {"log": "mangrove_wood", "planks": "mangrove_planks", "wall": "off", "fence": "mangrove_fence", "gate": "mangrove_fence_gate", "button": "off", "leaves": "oak_leaves"}
}
```

**Orchard trees and hawthorns** (crab apple, plum, cherry, mountain ash) are halfway: a trunk of 1.4 to 4, a ring of 3 or 4 from `first` 0.65 at
0.14 to 0.18, `gravity` 0.04, and blossom or berries as the first plant layer.

![Vine maple, sumac, willow, crab apple, serviceberry, juniper, hop tree](guide-images/species-small.png)

### 18.5 Palm and weeping willow

Open `presets/trees/palm.json` and `willow.json` to see these in full.

**Palm.** No leaf blocks at all. `frond` is an `absolute` level with 13 children at `first` 0.95 and `"wood": false`; `leaflet` grows on it as
`opposite_distichous`, also without wood. Plant layers draw them: `fern` near `frond` and `large_fern` near `leaflet`, both with `nearDistance` 0.

**Weeping willow.** A normal broadleaf tree with one more level, `strand`: `"wood": false`, `length.absolute` 12, `gravity` 0.6, on the branches. A layer
of `tall_grass` lower halves with `nearBranch` `strand` and `nearDistance` 0 draws the strands.

### 18.6 One species in several sizes

![Western redcedar from XS to XL](guide-images/sizes-redcedar.png)

The packs make each species in up to five sizes, because a young tree is not a small old tree:

| | XS and S | M | L and XL |
|---|---|---|---|
| Trunk | Walls or fences through `trunkFullRadius` | One block wide | 2x2 or more |
| Crown | Starts near the ground, narrow | Typical | Higher, wider, more irregular |
| Root flare | None | Small | Small, with roots |
| `sizeVariance` | About 0.2 | About 0.12 | 0.07 to 0.1 |

Start from the M design, change `trunk.length`, bough lengths, the envelope, `internodeLength` and `radius`, and keep the blocks and plant layers. `sizeScale`
alone is not enough, since it also scales leaf clusters and the spaces between branches.

## 19. Bushes

A bush is a patch of ground cover up to 3 blocks high, not a small tree. It has `"type": "bush"` and no levels, forces, simple settings or decorators. Most
of it is plant layers.

![The four built-in bushes](guide-images/bush-presets.png)

```json
{
  "name": "hardhack",
  "type": "bush",
  "size": 3, "sprawl": 0.8, "coverage": 1, "height": 2,
  "branches": 0.15, "fences": 0.1, "leafAmount": 0.25,
  "blocks": {"fence": "mangrove_fence", "gate": "mangrove_fence_gate", "leaves": "oak_leaves"},
  "plantLayers": [
    {"name": "layer 1", "blocks": "allium", "chance": 0.15},
    {"name": "layer 2", "blocks": "lilac", "chance": 0.3},
    {"name": "layer 3", "blocks": "bamboo[leaves=none]", "chance": 0.1, "onTop": "allium"},
    {"name": "layer 4", "blocks": "tall_grass", "chance": 0.4}
  ],
  "tree": {"biome": "minecraft:swamp"}
}
```

### Settings

**`size`**: radius of the patch on flat ground.
![Size 1.5, 3 and 6](guide-images/bush-size.png)

**`sprawl`**: from one tight patch to ragged with runners. Seen from above:
![Sprawl 0, 1 and 3](guide-images/bush-sprawl.png)

**`coverage`**: how much of the patch the plants fill. Use 1 unless you want bare ground between them.
![Coverage 0.3, 0.6 and 1](guide-images/bush-coverage.png)

**`height`**: tallest branches and leaf clumps. Plants on top can add one, up to 3.
![Height 1, 2 and 3](guide-images/bush-height.png)

**`branches`**: share of the patch that starts a leaf clump.
![Branches 0, 0.14 and 0.4](guide-images/bush-branches.png)

**`fences`**: share of clumps that show wood. Keep it low; a bush is far more plants than fences.
![Fences 0, 0.3 and 1](guide-images/bush-fences.png)

**`leafAmount`**: how full the clumps are.
![Leaf amount 0, 0.35 and 1](guide-images/bush-leafAmount.png)

### Plants

Layers use `blocks`, `chance`, `doubleHalf` and `onTop`. The first layers have priority, so list flowers and fruit first and filler such as `short_grass`
or `bush` last, with the highest chance.

- `onTop` needs a full-height block below it, such as `bamboo[leaves=none]` or a two-block plant. On short grass or a `bush` a flower floats. Mix those side
  by side instead: `{"bush": 1, "oxeye_daisy": 1}`.
- Check the colors of flowers and fruit in the picture, not by name.

![Twelve bushes from the packs](guide-images/bush-species.png)

| Kind | Recipe | Example |
|---|---|---|
| Evergreen ground cover | High `leafAmount` 0.55 to 0.9, `sprawl` 1.5 to 2, ferns | Salal, common juniper |
| Brambles | `blocks.fence` `iron_bars`, `gate` `off`, `sweet_berry_bush[age=3]`, `bush` | Salmonberry, raspberries |
| Big leaves | `big_dripleaf`, and `bamboo[leaves=none]` with `lily_pad` on top | Devil's club |
| Flower spikes | `lilac` and `allium`, some on bamboo | Hardhack |
| Colored stems | `crimson_fence`, `fences` 0.9, `red_shrub` | Red-osier dogwood |
| Dry scrub | `sprawl` 0.2 to 0.4, `pale_oak_leaves`, `dead_bush`, `short_dry_grass`, biome `savanna` | Sagebrush |
| Berries | `sweet_berry_bush[age=3]` and green filler | Winterberry |

Shrubs taller than 3 blocks look too small as a bush. Make them as a [shrubby tree](#184-shrubby-small-trees).

### Survival and placement

`"shapes": {"mode": "survival"}` puts a log in each clump instead of fences and keeps all plants on the ground. The editor has no switch for this, so write it in
the design or use the plugin's option.

![Advanced and survival](guide-images/bush-survival.png)

In the plugin, bushes follow the ground: they spread slowly over steps and stop at drops of more than 2 blocks. **Sprawl %** in the layer scales how far.

## 20. Variation, slopes and forests

**Variation.** Every design should give trees that differ but are clearly one species. Good starting values:

| Setting | Value |
|---|---|
| `tree.roll.treeVariance` | 180 |
| `tree.sizeVariance` | 0.07 to 0.2, more for small trees |
| Trunk `length.absolute.treeVariance` | 5 to 10% of the length |
| Bough length `branchVariance` | 10 to 15% of the length |
| `startAngle` `branchVariance` | 0.03 to 0.06 |

If one seed looks bad, lower the variances rather than avoid the seed.

**Slopes.** The plugin sets the slope for each tree. To preview one, use the **Environment** page or `--slope`. `slopeRecovery` is how much of the trunk it takes
to turn upright:

![Flat, 25 degrees, 45 degrees, and 45 with recovery 0 and 1](guide-images/tree-slope.png)

Exported files are always grown for flat ground. Use `--root-depth` 2 or 3 so they can sink into uneven ground.

**Forests.** **Sample scene** on the Environment page plants the design on a hill. Look at it before you use a design on a map: repeated shapes and flat tops
show up at once.

![Sample scene](guide-images/env-scene.png)

**Dead and fallen trees.** Do not make separate designs for these. The plugin's **Add dead trees** makes them from the designs in the layer; see
[its README](ArborPlugin/README.md#dead-trees).

## 21. Guide for AI agents

### Order of work

1. **Pin down the target.** Species, height in blocks, advanced or survival, and the file path. For a photo, note the crown outline, share of bare trunk, number of main
   limbs and their angle, bark color, leaf color and how open the crown is.
2. **`new_design`** without a template for a tree. For a bush, always use the nearest of `leafy_bush`, `berry_bush`, `dry_scrub`, `fern_thicket`.
3. **Shape first.** Send all `levels` in one `edit_design` call, starting from the [recipe](#18-species-recipes) for that kind of tree. Look at it with `render` and
   `wireframe`. Do not touch leaves or blocks until the wireframe is right.
4. **Leaves and `shapes`.** Then set `leafBlockDensity`.
5. **Blocks.** Use `block_colors` for bark and leaf colors, and `list_blocks` for names and states.
6. **Plant layers, biome, decorators.**
7. **Compare and correct.** Change 2 or 3 settings per round. `compare` shows one setting at several values. `undo` takes back an edit.
8. **`render_variations`** with 6 or more seeds. Every one must look right.
9. **Survival.** Render with `survival` true and tune `survival.shapes`.
10. **`validate`**, then `export` if asked. Use `export_library` for trees only.

### Rules

- The reply to an edit says how many blocks changed. If it is 0, the setting did nothing, so do not render; find out why (see [troubleshooting](#23-troubleshooting)).
- Images cost context. Use the wireframe for shape, `render_closeup` for details, and `high_detail` only when a normal picture is not enough.
- Never judge a block by its name.
- Look up a setting with `describe_settings` (one section or one word) or in [section 24](#24-all-settings). Do not guess names: unknown settings are refused by `edit_design` and
  ignored in a file.
- Do not add trunks or levels to make a trunk thicker. Change `radius`.
- Do not overwrite a design you were only asked to look at. Copy it first.
- `render_display` also writes a `.json` next to the picture, with the same name. Never save it as `<design>.png` beside `<design>.json`, or it replaces the design.
- Judge honestly. Say what still differs from the photo instead of calling it done.

### From what you see to what you change

| The picture shows | Change |
|---|---|
| Crown too wide or narrow | Bough `length`, or `shapeControl.radius` |
| Crown starts too low or high | Bough `generation.first`, `crownBase` |
| Limbs too flat or steep | Bough `orientation.startAngle` |
| One straight pole in a broadleaf tree | Shorter trunk, `first` 0.85, 3 long limbs ([18.2](#182-forking-broadleaf-trees)) |
| Crown too solid | Higher `leafBlockDensity`, flatter `scale.y`, more `noiseStrength` |
| Crown too thin | Lower `leafBlockDensity`, then more `leaves[].size` |
| Bare fences everywhere | Lower `leafBlockDensity`, `thinCoverage`, `fineBranchChance`, `gateChance` |
| Trunk too thick | Trunk `radius.absolute`, then `flares.radius` |
| Looks like a stack of cubes | Plant layers |
| Two greens that do not match | Another `tree.biome` or leaf block |

## 22. Checklist

Before you call a tree finished:

- [ ] The outline fits the species from the front, side and top
- [ ] Height in blocks is right, and `maxHeight` does not cut the top
- [ ] The trunk is slim, one color, and joins the branches without gaps
- [ ] Root flare is small, or absent on thin trunks
- [ ] Far more leaves and plants than fences; no bare ends sticking out
- [ ] Plants on top of the foliage; a conifer's tip is finished with ferns
- [ ] Biome set, and grass and leaf colors match
- [ ] At least 6 seeds look right, and different
- [ ] Decorators you want have `"enabled": true`
- [ ] The survival version is acceptable, if you need one
- [ ] The design loads without unknown settings or blocks

For a bush: distinct from the others in its set, more plants than fences, nothing floating, right flower color.

## 23. Troubleshooting

| Problem | Cause | Fix |
|---|---|---|
| A level has no branches | `first` to `last` is shorter than one step, and `spread` pushed the only group past `last` | Smaller step, `spread` 0, or `clip` false |
| Changing `leafBlockDensity` works backwards | Higher needs denser leaves | Lower it for more leaves |
| No leaf blocks at all | `leafBlockDensity` is 0 or left out | Set 0.5 to 0.8 |
| Leaves appear only where clusters overlap | `strength` is below `leafBlockDensity` | Raise `strength` or lower the limit |
| Moss, vines or pinecones do not show | `enabled` is missing | Add `"enabled": true` |
| Fungus or lichen on some trees only | `trees` is below 1 | Raise `trees` |
| Plants cover the trunk | `side` is `any` or `outer` with `leafDensity` from 0 | Lowest `leafDensity` 0.05, or side `top` |
| A plant layer places nothing | An earlier layer took the spots, or no place fits all its limits | Move it up; widen its ranges |
| Flowers float | Placed `onTop` of a short plant | Mix them side by side |
| Flat top | `maxHeight` cuts it | Raise `maxHeight` |
| Longer boughs change nothing | The envelope cuts them | Widen `shapeControl.radius` |
| Wider envelope changes nothing | Branches do not reach it | Longer boughs |
| Branches shoot past or swirl | Bending values too large | `gravity` below 0.1, `curl*` below about 5 |
| Posts beside the trunk | Smoothing with walls and fences | `smoothFenceDepth` 0, `smoothWallDepth` 0.08 or less |
| Branches in the ground | Low, drooping boughs | `prune.ground` 1 |
| "too large or too deeply branched" | Branch counts multiply from level to level | Fewer children, larger steps, fewer levels |
| Biome color missing in game | Older than 1.18, or **Keep the world's biomes** is on | |
| Grass or parts of cacti missing after a WorldPainter export | **Plants: remove from invalid blocks** | Turn it off |
| Unknown block warning | The block is newer than your Minecraft | Choose another; see `list_blocks` |
| A setting has no effect | Spelled wrong, or belongs to another mode, such as `frequency` with `phyllotaxy` | Look for the unknown-setting notice; check the [mode table](#7-placing-branches) |

---

## 24. All settings

Every setting with its allowed values and what you get when you leave it out. `[]` means an entry of a list. **needed** means the design does not load without it.
Settings of `survival.shapes` that are not listed there take the value from `shapes`.

### Whole design

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `name` | Name | text | **needed** | The design's name, used for exported files. |
| `type` | Type | `bush`, `cactus`, `tree` | `tree` | `tree`, `bush` for ground cover, or `cactus`. |

### `tree`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `tree.sizeScale` | Size scale | number 0.001 to 1000 (× multiplier) | 1 | Scales every distance in the design at once, so the whole tree grows or shrinks evenly. 1 keeps it as written; 2 doubles it. |
| `tree.maxHeight` | Maximum height | number 1 to 384 (blocks) | **needed** | Height where growth is cut off. Branches that reach above it are trimmed, so it is a ceiling, not a target height. |
| `tree.roll` | Tree rotation | param (degrees) | 0 | Turns the whole tree around its vertical axis. Give it a tree variance of 180 so each seed faces a different way. |
| `tree.trunkSpread` | Trunk spread | number 0 to 64 (blocks) | 0 | Typical distance of each trunk from the center when the tree has several trunks. Has no effect on a single trunk. |
| `tree.sizeVariance` | Size variance per tree | number 0 to 0.9 (fraction) | 0 | Largest random change to each tree's overall size. 0.15 makes each seed between 85% and 115% of the written size; 0 makes every seed the same size. |
| `tree.groundNormal` | Ground slope normal | `[x, y, z]` | [0, 1, 0] | The direction the ground faces, for a tree on a slope. [0, 1, 0] is flat ground; y must be positive. Length does not matter. |
| `tree.slopeRecovery` | Trunk slope recovery | number 0 to 1 (fraction of trunk length) | 0.3 | On sloped ground the trunk starts square to the slope; this is how much of the trunk it takes to turn back to upright. 0 grows straight up at once. |
| `tree.biome` | Biome | text (biome name, such as minecraft:swamp) | unset | The biome the tree's crown is set to when it is placed in a world, which tints its leaves and the grass under it. Leave it unset to keep the world's own biome; the preview then tints as plains does. Needs Minecraft 1.18 or later. |

### `information`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `information.commonName` | Common name | text | unset | The species' everyday name. |
| `information.aliases` | Other names | list of texts | unset | Other names the species goes by. |
| `information.scientificName` | Scientific name | text | unset | The species' scientific name. |
| `information.plantType` | Plant type | `tree`, `shrub`, `cactus` | unset | What the species is in nature. `type` sets whether Arbor grows a tree, a bush or a cactus. |
| `information.leafType` | Leaf type | `broadleaf`, `needle`, `scale` | unset | Flat leaves, needles as on pines, or scales as on cedars. |
| `information.leafHabit` | Evergreen or deciduous | `evergreen`, `deciduous` | unset | Whether it keeps its leaves all year. |
| `information.nativeRegions` | Native regions | list of texts | unset | Where it grows wild. |
| `information.habitats` | Habitat | list of texts | unset | The kinds of place it grows in. |

### `simple`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `simple.sizeVariety` | Size variety | number 0 to 1 (fraction) | the design's `sizeVariance` | Replaces the species' size variance per tree: how much tree size differs between seeds. 0.2 gives 80% to 120%. |
| `simple.crownStart` | Crown starts at | number 0 to 0.95 (share of trunk, 0 to 0.95) | the design's own | How far up the trunk the lowest branches grow, so the trunk below is bare. 0.5 starts the crown halfway up; 0.95 leaves 95% bare trunk. |
| `simple.size` | Size | number 0.25 to 3 (× multiplier) | 1 | Scales the whole tree evenly without changing its shape. 1 keeps the species' size; 2 doubles it. |
| `simple.height` | Trunk height | number 0.25 to 3 (× multiplier) | 1 | Makes the trunk shorter or taller while the crown keeps its width. 1 keeps the species' height; 1.5 is half again as tall. |
| `simple.crownWidth` | Crown width | number 0.25 to 3 (× multiplier) | 1 | Makes the crown narrower or wider by scaling branch lengths and the crown radius together. 1 keeps the species' width. |
| `simple.trunkThickness` | Trunk thickness | number 0.25 to 3 (× multiplier) | 1 | Makes the trunk thinner or thicker. 1 keeps the species' thickness. |
| `simple.branchDensity` | Branch density | number 0.25 to 3 (× multiplier) | 1 | Changes the total number of final branches. 1 keeps the species' count; 2 roughly doubles it. |
| `simple.branchAngle` | Branch angle | number -60 to 60 (degrees) | 0 | Added to every branch's start angle. Positive spreads branches out toward horizontal; negative points them up. |
| `simple.droop` | Droop | number -2 to 2 | 0 | Vertical pull on all branches. Positive lets branches hang down; negative lifts them. 0 keeps the species as written. |
| `simple.twist` | Twist | number 0 to 5 (× multiplier) | 1 | Scales how much branches wander. 0 makes them straight; 1 keeps the species; higher is more crooked. |
| `simple.logBranches` | Log branches | number 0.25 to 4 (× multiplier) | 1 | How many branches are drawn as full logs instead of walls and fences. 1 keeps the species; 2 turns branches half as thick into logs, for a chunkier tree; below 1 draws more fences. |
| `simple.leafFullness` | Leaf fullness | number 0.25 to 2 (× multiplier) | 1 | Scales leaf cluster size and density together. Below 1 is sparser foliage; above 1 is fuller. |
| `simple.windLean` | Wind lean | number 0 to 2 ((up to 2)) | 0 | A steady sideways lean, as if the tree grew in constant wind. 0 is no lean. |

### `shapeControl` (crown)

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `shapeControl.style` | Crown shape style | `envelope`, `none` | `none` | Whether a crown envelope limits the branches. none lets branches grow freely; envelope keeps them inside the crown radius curve below. |
| `shapeControl.crownBase` | Crown base height | number ≥ 0 (blocks (before size scale)) | 0 | Height where the crown envelope starts. Below it the envelope does not limit branches. |
| `shapeControl.relativeRadius` | Radius as share of tree height | `true` / `false` | `false` | When on, the crown radius curve is a share of the tree's height (0.3 is 30%) instead of blocks. |
| `shapeControl.radius` | Crown radius by height | curve ([height 0 to 1, radius]) | `8` | The crown's radius at each height, from the crown base (0) to the tree top (1). Radius is in blocks before size scale, or a share of tree height when relative. |
| `shapeControl.action` | At the crown edge | `scaleLength`, `stop` | `stop` | What happens to a branch that reaches the crown edge. stop cuts it at the edge; scaleLength shortens it before it grows so it just fits. |
| `shapeControl.steer` | Steer along crown edge | number ≥ 0 | 0 | How strongly branches near the crown edge turn to run along it instead of poking out. 0 does not steer. |
| `shapeControl.lumpiness` | Crown lumpiness | number 0 to 1 (share of radius) | 0 | How far the crown's edge bulges out and dents in, so the crown reads as several rounded masses instead of one smooth dome. Each tree gets its own lumps. 0 is smooth; 0.2 to 0.35 suits an oak. |
| `shapeControl.lumpSize` | Lump size | number 0.5 to 64 (blocks (before size scale)) | 6 | Typical width of one bulge of the crown. Large values give a few big masses; small values give many small bumps. |

### `forces[]`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `forces[].name` | Force name | text | **needed** | The force's name. Each level's force response refers to the force by this name. |
| `forces[].type` | Force type | `attractor`, `curl`, `direction`, `wind` | **needed** | How the force pushes branches. direction pushes one way everywhere; attractor pulls toward a point (like the sun); curl spins branches around an axis; wind pushes sideways with gusts and grows with height. |
| `forces[].vector` | Direction | `[x, y, z]` | needed, except for `attractor` | The way a direction or wind force pushes, or the axis a curl force spins around. [1, 0, 0] points along x. Length does not matter. |
| `forces[].strength` | Strength | number (bend per block grown) | 1 | How much the force bends branches for each block they grow. Small values such as 0.02 to 0.05 are typical; negative values push the other way. |
| `forces[].falloff` | Distance falloff | number ≥ 0 (per block) | 0 | How fast the force weakens with distance: strength is divided by 1 + falloff × distance. 0 is equally strong everywhere. |
| `forces[].directionVariance` | Wind direction variance | number 0 to 180 (degrees) | 0 | Largest random turn of the wind's heading, chosen once per tree, so seeds lean different ways. |
| `forces[].gust` | Gust strength | number 0 to 1 | 0.3 | How much gusts raise and lower the wind through the tree, giving uneven, wind-tossed branches. 0 is steady wind. |
| `forces[].gustSize` | Gust size | number 0.5 to 256 (blocks) | 12 | Typical size of one gust. Small gusts vary branch to branch; large ones sweep whole sides of the tree. |
| `forces[].heightPower` | Wind increase with height | number 0 to 8 (power) | 1 | How fast the wind grows from the ground to the tree top. 0 is equally strong at every height; 1 grows evenly with height; 2 is strongest near the top. |
| `forces[].flexibility` | Thin branch flexibility | number 0 to 16 (× extra bend) | 1.5 | Extra wind bend on thin branches. Branches 1 block in radius or thicker get none; thinner ones bend more. |
| `forces[].position` | Attractor position | `[x, y, z]` (x, y, z in blocks) | needed for `attractor` | The point an attractor force pulls toward, measured from the trunk base. [0, 90, 0] is high above the tree, like the sun. |

### `levels[]`: basics

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].name` | Level name | text | **needed** | This level's unique name. Child levels, leaves and plant layers refer to it by name. |
| `levels[].parent` | Parent level | text | the level before | The level this one grows from. Left out, it grows from the level just before it. |
| `levels[].segmentLength` | Segment length | number 0.25 to 16 (blocks) | 1 | Length of each straight step a branch grows in. Smaller steps make smoother curves but cost more work. |
| `levels[].wood` | Draw as wood | `true` / `false` | `true` | Whether this level becomes wood. When off, its branches are invisible and only carry leaves or guide plant layers. |

### `levels[].generation` (placement; also used by `leaves[]`)

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].generation.mode` | Placement mode | `absolute`, `bifurcation`, `flood`, `interval`, `parent`, `phyllotaxy`, `proportional` | **needed** | How children are placed on each parent: flood (count at random positions), absolute (count spaced evenly), proportional (density per block of parent), interval (groups at a set spacing), phyllotaxy (plant-like node patterns), bifurcation (at the parent's bends), or parent (the trunk only: at the origin). |
| `levels[].generation.first` | First position | number 0 to 1 (along parent) | 0 | Earliest point on the parent where children grow, from 0 (base) to 1 (tip). 0.3 leaves the bottom 30% bare. |
| `levels[].generation.last` | Last position | number 0 to 1 (along parent) | 1 | Latest point on the parent where children grow, from 0 (base) to 1 (tip). |
| `levels[].generation.clip` | Clip to range | `true` / `false` | `true` | Whether children pushed outside the first-to-last range by offsets are removed instead of kept. |
| `levels[].generation.rotation` | Rotation | param (degrees) | 0 | Added to each child's roll around its parent. |
| `levels[].generation.position` | Position offset | param (fraction of parent length) | 0 | Shifts each child along the parent; with variance it scatters children. |
| `levels[].generation.sink` | Sink into parent | param (blocks) | 0 | How far each child starts inside its parent, behind its attachment point, so joints look grown in. |
| `levels[].generation.pruning` | Pruning curve | curve ([position 0 to 1, value]) | `1` | Over the parent's length from base (0) to tip (1): children are removed wherever the curve is below 0.5. |
| `levels[].generation.knockout` | Random removal | param (chance) | 0 | Chance of removing each child, for an irregular, gappy look. |
| `levels[].generation.extendParent` | Extra tip children | whole number 0 to 16 (count) | 0 | Extra children placed at the parent's tip that continue in its direction, so the parent seems to keep growing. |
| `levels[].generation.count` | Count | param (count) | 1 | Children in total for flood and absolute modes, or per group in interval mode. For the trunk level, the number of trunks. |
| `levels[].generation.density` | Count per block | param (per block of parent length) | 1 | Children for each block of parent length, in proportional mode. Longer parents get more children. |
| `levels[].generation.frequency` | Group spacing | param (blocks) | 2 | Distance between groups along the parent, in interval mode. |
| `levels[].generation.phyllotaxy` | Phyllotaxy pattern | `alternate_distichous`, `alternate_random`, `opposite_decussate`, `opposite_distichous`, `opposite_random`, `whorled` | `alternate_distichous` | Node pattern in phyllotaxy mode: opposite_distichous (pairs facing one way), opposite_decussate (pairs turning 90° each node), opposite_random, alternate_distichous (single children on alternate sides), alternate_random, or whorled (rings of several). |
| `levels[].generation.childrenPerNode` | Children per node | whole number 1 to 32 (count) | 3 | How many children each ring has in the whorled pattern. |
| `levels[].generation.internodeLength` | Internode length | param (blocks) | 2 | Distance between nodes in phyllotaxy mode. |
| `levels[].generation.spread` | Position spread | number 0 to 1 (fraction of group spacing) | 0 | Random shift of each child along the parent, so groups are less regular. |
| `levels[].generation.spiral` | Spiral angle | number (degrees) | 137.5 | Roll added for each child or group, so they spiral around the parent. 137.5 gives the even spread seen in many plants. |
| `levels[].generation.limit` | Group limit | whole number 0 to 100000 (count) | 0 | Most groups or bends used per parent. 0 means no limit. |
| `levels[].generation.align` | Align to sky | number 0 to 1 | 0 | How far children turn toward the sky around the parent, so they grow from the parent's upper side. 0 keeps them all around. |
| `levels[].generation.balance` | Group balance | number 0 to 1 | 0 | How far each group rotates to fill the gaps left by the previous group. |
| `levels[].generation.threshold` | Bend threshold | number 0 to 180 (degrees) | 20 | In bifurcation mode, the smallest bend in the parent that can grow a child. |
| `levels[].generation.spacing` | Bend spacing | number ≥ 0 (blocks) | 2 | In bifurcation mode, the smallest distance between chosen bends. |
| `levels[].generation.locality` | Bend preference | number 0 to 1 | 0 | In bifurcation mode, which bends are chosen first: 0 sharpest first, 1 gentlest first. |

### `levels[].length`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].length.min` | Minimum length | number ≥ 0 (blocks) | 0 | The shortest a branch may be. |
| `levels[].length.max` | Maximum length | number ≥ 0 (blocks) | no limit | The longest a branch may be. |
| `levels[].length.absolute` | Length in blocks | param (blocks) | 0 | The branch's base length. It is added to the parent- and radius-based lengths. |
| `levels[].length.percentOfParent` | Fraction of parent length | param (fraction of parent length) | 0 | Length added as a share of the parent's length. 0.5 makes a branch half as long as its parent. |
| `levels[].length.percentOfRadius` | Multiple of radius | param (× branch base radius) | 0 | Length added as a multiple of the branch's own base radius, so thicker branches grow longer. |
| `levels[].length.shapeScale` | Crown fit scale | number ≥ 0 (× multiplier) | 1 | With the crown action scaleLength, scales the length that fits inside the crown. Above 1 lets branches poke past the edge. |
| `levels[].length.stopShapeControl` | Ignore crown shape | `true` / `false` | `false` | When on, this level and its children ignore the crown envelope. |
| `levels[].length.crownReach` | Crown reach | number 0.05 to 2 (share of crown radius, 0.05 to 2) | 1 | How far toward the crown's edge this level may grow: 1 reaches the edge, 0.75 stops a quarter of the way short. Lower it on big limbs so the outer twigs and leaves form the edge, and branch ends stop at different distances instead of on one surface. |

### `levels[].orientation`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].orientation.startAngle` | Start angle | param (fraction of 180°) | 0.5 (trunk 0) | Angle between the branch and its parent's direction where it starts: 0 continues straight, 0.5 is square to the parent (90°), 1 points back. |
| `levels[].orientation.startRoll` | Start roll | param (degrees) | 0 | Added to the branch's roll around its parent. |
| `levels[].orientation.alignment` | Align frame to sky | number 0 to 1 | 0 | How far the roll's zero direction turns toward the sky, so roll angles are measured from up instead of a fixed side. |

### `levels[].shape` (bending)

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].shape.gravity` | Gravity | param (bend per block grown) | 0 | Bends the branch downward as it grows. Small values such as 0.02 droop gently; negative values bend it upward. |
| `levels[].shape.ancestor` | Pull toward parent | param (bend per block grown) | 0 | Bends the branch toward its parent's direction as it grows; negative values bend it away. |
| `levels[].shape.straightness` | Straightness | param | 0 | Reduces random wander near the branch's base, so it leaves its parent cleanly. 0 wanders everywhere. |
| `levels[].shape.twist` | Twist | param (degrees per block) | 0 | Turns the branch's heading around its starting direction, this many degrees for each block grown, for a corkscrew look. |
| `levels[].shape.curlUp` | Curl along parent | param (degrees per block) | 0 | Bends the branch toward the parent's direction, about this many degrees for each block grown. |
| `levels[].shape.curlRight` | Curl sideways | param (degrees per block) | 0 | Bends the branch sideways around the parent, about this many degrees for each block grown. |
| `levels[].shape.curlOut` | Curl outward | param (degrees per block) | 0 | Bends the branch away from the parent, about this many degrees for each block grown. |
| `levels[].shape.zigzag` | Zigzag angle | param (degrees) | 0 | Angle of each side-to-side zigzag turn. 0 is no zigzag. |
| `levels[].shape.zigzagLength` | Zigzag length | param (blocks) | 3 | Length of each zigzag leg. |

### `levels[].noise`, `jink`, `path`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].noise.earlyAmount` | Growth noise | param (turn per block grown) | 0 | Random turning while the branch grows. It builds up into broad curves, so the branch ends up somewhere different. |
| `levels[].noise.earlyTurbulence` | Growth noise detail | number 0 to 1 | 0.5 | How often the growth noise changes along the branch: low gives long smooth curves, high gives many small turns. |
| `levels[].noise.earlyThreshold` | Growth noise threshold | number 0 to 1 | 0 | Growth noise smaller than this is ignored, so only bigger turns remain. |
| `levels[].noise.lateAmount` | Offset noise | param (blocks) | 0 | Largest sideways wobble added after the branch has grown. It roughens the branch without changing where it goes. |
| `levels[].noise.lateTurbulence` | Offset noise detail | number 0 to 1 | 0.5 | How often the wobble changes along the branch: low is gentle waves, high is jagged. |
| `levels[].noise.lateSmooth` | Offset noise smoothing | number 0 to 1 | 0 | Smooths the wobble by using fewer changes. |
| `levels[].jink.amount` | Jink amount | number 0 to 1 | 0 | How far the branch is straightened into angular pieces with sharp kinks between them. 0 keeps it smooth. |
| `levels[].jink.segments` | Jink segments | param (count) | 4 | How many straight pieces the branch is split into. |
| `levels[].jink.uniformity` | Jink uniformity | number 0 to 1 | 0.5 | How evenly the pieces are spaced: 0 irregular, 1 even. |
| `levels[].path.amount` | Wave size | param (blocks) | 0 | Height of a regular wave along the branch. 0 is no wave. |
| `levels[].path.twist` | Wave twist | number (degrees per wave) | 0 | How far the wave's side direction turns each wave, so it spirals instead of staying flat. |
| `levels[].path.length` | Wave length | number ≥ 0.25 (blocks) | 8 | Distance of one full wave along the branch. |
| `levels[].path.offset` | Wave phase | param (fraction of a wave) | 0 | Shifts where the wave starts along the branch. |

### `levels[].break`, `prune`, `forces`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].break.chance` | Break chance | number 0 to 1 (chance) | 0 | Chance that a branch of this level breaks off part way, for an old or storm-damaged look. |
| `levels[].break.spot` | Break position | param (fraction of length kept) | 0.7 | How much of the branch is kept when it breaks, from 0.05 to 1. |
| `levels[].prune.interior` | Prune inward branches | number 0 to 1 (chance) | 0 | Chance of removing branches that point back toward the trunk, more for those that point more directly. |
| `levels[].prune.up` | Prune upward branches | number 0 to 1 (chance) | 0 | Chance of removing branches that point up, more for steeper ones. |
| `levels[].prune.down` | Prune downward branches | number 0 to 1 (chance) | 0 | Chance of removing branches that point down, more for steeper ones. |
| `levels[].prune.general` | Prune at random | number 0 to 1 (chance) | 0 | Chance of removing any branch of this level. |
| `levels[].prune.ground` | Prune below ground | number 0 to 1 (chance) | 0 | Chance of removing branches that dip below ground level. |
| `levels[].forces.<force name>` | Force response | param (× multiplier) | 1 | How strongly this level responds to the force of that name: 1 fully, 0 ignores it, negative pushes the other way. |

### `levels[].radius`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].radius.min` | Minimum radius | number ≥ 0 (blocks) | 0 | The thinnest a branch may start. |
| `levels[].radius.max` | Maximum radius | number ≥ 0 (blocks) | no limit | The thickest a branch may start. |
| `levels[].radius.absolute` | Radius in blocks | param (blocks) | 0 | The branch's base radius (half its thickness). It is added to the parent-based radius. |
| `levels[].radius.percentOfParent` | Fraction of parent radius | param (fraction of parent radius) | 0 | Radius added as a share of the parent's radius where the branch attaches. |
| `levels[].radius.taper` | Taper curve | curve ([position 0 to 1, × radius]) | `[[0, 1], [1, 0.15]]` | How the radius changes along the branch from base (0) to tip (1), as a multiplier: [[0, 1], [1, 0.2]] narrows to 20% at the tip. |
| `levels[].radius.clampToParent` | Limit to parent radius | `true` / `false` | `true` | Keeps a branch from starting thicker than its parent at the attachment point. |
| `levels[].radius.lengthCompensation` | Taper compensation | number 0 to 1 | 0 | Reduces the taper toward the tip, so long branches stay thicker further out. |
| `levels[].radius.lengthKillRatio` | Maximum length to radius | number ≥ 0 (ratio) | 0 | Removes branches whose length divided by base radius is above this, so overly long, thin branches vanish. 0 turns this off. |

### `levels[].flares`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `levels[].flares.radius` | Flare radius | number ≥ 0 (× branch radius) | 0 | Extra radius at the very base, like the buttress of a big trunk. 1 doubles the radius there. |
| `levels[].flares.height` | Flare height | number ≥ 0 (blocks) | 0 | How far up the branch the flare fades out. |
| `levels[].flares.pinch` | Flare pinch | number 0.05 to 16 (power) | 1 | How fast the flare fades: higher values keep it tight to the base. |
| `levels[].flares.lobes` | Flare lobes | whole number 0 to 32 (count) | 0 | Number of root-like bulges around the base. 0 flares evenly all round. |
| `levels[].flares.noise` | Flare noise | number 0 to 1 | 0 | Irregularity of the flare around the branch. |
| `levels[].flares.angle` | Flare angle | param (degrees) | 0 | Turns the lobes around the branch. |
| `levels[].flares.rootLength` | Root length | number 0 to 64 (blocks) | 0 | How far surface roots run out from the trunk. Longer roots also come in greater number, 2 to 4, at most one per lobe. 0 grows no roots. |
| `levels[].flares.rootHeight` | Root height | number 1 to 16 (blocks) | 2 | Height of a root where it leaves the trunk. |
| `levels[].flares.rootDepth` | Root depth underground | number 0 to 16 (blocks) | 2 | How far roots continue down into the ground. |

### `leaves[]`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `leaves[].parent` | Parent level | text | **needed** | The branch level whose branches carry these leaf clusters. |
| `leaves[].size` | Cluster size | param (blocks) | 2 | Radius of each leaf cluster. |
| `leaves[].sizePercentOfParent` | Size from parent length | param (fraction of parent length) | 0 | Extra cluster radius as a share of the carrying branch's length, so longer branches carry bigger clusters. |
| `leaves[].scale.x` | Width | number 0.01 to 100 (× multiplier) | 1 | Cluster radius multiplier across the cluster, on its side-to-side axis. |
| `leaves[].scale.y` | Length along branch | number 0.01 to 100 (× multiplier) | 1 | Cluster radius multiplier along the cluster's stretch axis. |
| `leaves[].scale.z` | Depth | number 0.01 to 100 (× multiplier) | 1 | Cluster radius multiplier across the cluster, on its front-to-back axis. |
| `leaves[].elongation` | Elongation | number 0.01 to 100 (× multiplier) | 1 | Stretches clusters along their stretch axis only. Above 1 makes them longer. |
| `leaves[].skyInfluence` | Sky influence | number 0 to 1 | 0 | How far each cluster's stretch and offset turn toward the sky instead of following the branch. |
| `leaves[].fold` | Fold above or below | number -1 to 1 | 0 | Moves clusters above (positive) or below (negative) the branch. |
| `leaves[].align` | Lean along branch | number -1 to 1 | 0 | Moves clusters toward the branch tip (positive) or base (negative). |
| `leaves[].reach` | Offset from branch | number 0 to 1 (of cluster size) | 0 | How far clusters sit off the branch, as a share of their size. |
| `leaves[].strength` | Cluster density | param | 1 | Leaf density at each cluster's center. Higher gives more solid foliage. |
| `leaves[].falloff` | Edge falloff | number 0.05 to 32 (power) | 2 | How fast density fades from center to edge. Higher gives softer, smaller-looking clusters. |
| `leaves[].noiseScale` | Noise size | number ≥ 0.05 (blocks) | 4 | Size of the noise pattern that breaks up foliage density. Small is fine-grained; large makes big gaps. |
| `leaves[].noiseStrength` | Noise strength | number 0 to 1 | 0.4 | How much the noise can remove. 0 gives smooth foliage; 1 gives very patchy foliage. |
| `leaves[].envelopeEdge` | Crown edge softness | number ≥ 0 (blocks) | 2 | Distance over which foliage fades out at the crown envelope's edge. |
| `leaves[].shadePruning.style` | Shade style | `exterior`, `interior`, `none` | `none` | Removes part of each cluster: none, interior (hollow clusters, like shaded inner leaves dying back), or exterior (only the inner part remains). |
| `leaves[].shadePruning.threshold` | Shade threshold | number 0 to 1 (from center) | 0.5 | Where removal starts, as a distance from the cluster's center (0) to its edge (1). |

### `shapes` (voxelizer)

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `shapes.fullRadius` | Logs from thickness | number ≥ 0 (blocks of radius) | 0.35 | Picks blocks by thickness, it does not make branches thicker: branches at least this thick are drawn as logs, thinner ones as walls or fences. Lower values draw more of the tree as logs, so it looks chunkier. |
| `shapes.wallRadius` | Walls from thickness | number ≥ 0 (blocks of radius) | 0.18 | Branches at least this thick, but thinner than Logs from thickness, are drawn as walls; thinner ones as fences. Lower values draw fewer fences. |
| `shapes.impliedRadius` | Implied branch radius | number ≥ 0 (blocks) | 0.075 | Branch ends thinner than this are drawn as leaf clusters instead of wood, so the finest twigs vanish into foliage. 0 keeps all wood. Outside Conquest Reforged mode it stops at `wallRadius`. |
| `shapes.wallGapChance` | Wall gap chance | number 0 to 1 (chance) | 0.05 | Chance of skipping a wall block along a side branch, which makes thin limbs look less solid. |
| `shapes.thinCoverage` | Thin branch coverage | number 0 to 1 (chance) | 1 | Chance that each fence position along a thin branch is placed. Lower values leave gaps in the finest branches. |
| `shapes.gateChance` | Fence gate chance | number 0 to 1 (chance) | 0.15 | Chance that a straight run of fence becomes a closed fence gate, for a flatter twig shape. |
| `shapes.gateInWallChance` | Lowered gate chance | number 0 to 1 (chance) | 0.25 | Chance that a fence gate uses its lowered (in-wall) look. |
| `shapes.openGateChance` | Open gate at splits | number 0 to 1 (chance) | 0.6 | Chance that a point where a thin branch splits becomes an open fence gate, which reads as a fork. |
| `shapes.impliedLeafSize` | Implied leaf size | number 0 to 64 (blocks) | 1.35 | Radius of the leaf clusters that replace those too-thin branch ends. |
| `shapes.impliedLeafStrength` | Implied leaf strength | number 0 to 1 | 0.75 | Density of the leaf clusters that replace too-thin branch ends. 1 is solid. |
| `shapes.deadBushChance` | Dead bush chance | number 0 to 1 (chance) | 0.5 | Chance that a crowded fence gets a dead bush or sapling on it, for a twiggy look. |
| `shapes.deadBushDensity` | Dead bush crowding | whole number 1 to 26 (count) | 5 | How many nearby fences and gates a fence needs to count as crowded and be able to get a dead bush. |
| `shapes.deadBushOffFenceChance` | Dead bush replaces fence | number 0 to 1 (chance) | 0.15 | Chance that the dead bush or sapling replaces the fence instead of sitting on top of it. |
| `shapes.smoothTrunk` | Smooth trunk | `true` / `false` | `false` | Softens the trunk's surface with stairs, slabs, walls and fences so thick trunks look rounder. |
| `shapes.smoothRoots` | Smooth roots | `true` / `false` | `false` | Softens roots with stairs and slabs, using the trunk's smoothing depths. |
| `shapes.smoothStairDepth` | Stair smoothing depth | number 0 to 1 (blocks of depth) | 0.2 | Surface blocks at most this deep inside the trunk can become stairs when smoothing. |
| `shapes.smoothSlabDepth` | Slab smoothing depth | number 0 to 1 (blocks of depth) | 0.38 | Surface blocks at most this deep inside the trunk can become slabs when smoothing. |
| `shapes.smoothWallDepth` | Wall smoothing depth | number 0 to 1 (blocks of depth) | 0.2 | Surface blocks at most this deep inside the trunk can become walls when smoothing. |
| `shapes.smoothFenceDepth` | Fence smoothing depth | number 0 to 1 (blocks of depth) | 0.36 | Surface blocks at most this deep inside the trunk can become fences when smoothing. |
| `shapes.buttonChance` | Trunk button chance | number 0 to 1 (chance) | 0 | Chance of a button on each suitable trunk face, as bark texture or knots. |
| `shapes.buttonSpacing` | Trunk button spacing | whole number 0 to 8 (blocks) | 3 | Smallest distance between two trunk buttons. |
| `shapes.tipCanopyDensity` | Bare tip trim density | number 0 to 1 (leaf density) | 0 | A thin branch tip needs at least this much leaf density around it to stay; bare tips sticking out of the crown are trimmed. 0 keeps bare tips. |
| `shapes.fineBranchChance` | Fine branch hint chance | number 0 to 1 (chance) | 0 | Chance that a branch too fine to draw is hinted with a short fence arm or gate instead of disappearing. |
| `shapes.fineGateChance` | Fine branch gate chance | number 0 to 1 (chance) | 0.35 | Chance that such a hint is an open fence gate instead of a fence arm. |
| `shapes.trunkFullRadius` | Thin trunk: no logs below | number ≥ 0 (blocks of radius) | 0 | A trunk thinner than this is drawn only with walls and fences, for saplings and very thin trees. 0 turns this off. |
| `shapes.saplingLeafDensity` | Sapling leaf density | number 0 to 1 (leaf density) | 0.15 | Where a crowded fence has at least this much leaf density, it gets a sapling instead of a dead bush. |
| `shapes.voxelRandomness` | Voxel randomness | number 0 to 1 | 0 | Overall irregularity when turning branches into blocks: jitters thickness thresholds and branch tips. 0 is perfectly regular. |
| `shapes.leafBlockDensity` | Full leaf block density | number 0 to 1 (leaf density) | 0 | Leaf density needed for a leaf block. Lower values give fuller, blockier foliage; higher values give sparser foliage. 0 places no leaf blocks. |
| `shapes.trimToCanopy` | Trim wood to canopy | `true` / `false` | `false` | Stops walls and fences at the last point that has leaves at or above it, so bare branch ends do not stick out of the crown. |
| `shapes.mode` | Voxelizer mode | `advanced`, `survival`, `conquest` | `advanced` | advanced uses every block shape, plants and fine detail; survival uses only logs, six-sided wood and leaves, with leaves kept within 6 blocks of a log so they do not decay; conquest uses the Conquest Reforged mod's tree blocks, see [section 26](#26-conquest-reforged-trees). |

### `survival.shapes`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `survival.shapes.leafBlockDensity` | Full leaf block density | number 0 to 1 (leaf density) | 0.12 | Leaf density needed for a leaf block. Lower values give fuller, blockier foliage; higher values give sparser foliage. 0 places no leaf blocks. |
| `survival.shapes.branchDensity` | Survival branch density | number 0.05 to 3 (× multiplier) | 0.5 | Survival mode only. Without fences every branch becomes a log, so fewer branches keep the tree from turning into a block of wood. 0.5 grows half as many final branches as Advanced; 1 grows the same number. |

### `blocks`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `blocks.log` | Logs | weighted blocks or rule | `oak_log` | Blocks for full-thickness wood, with weights for how often each is used, and how they mix: at random block by block, in clumps (noise rule), in height bands (height rule) or by branch level (level rule). |
| `blocks.junction` | Six-sided wood | weighted blocks or rule | `follows log` | Blocks used where wood turns or branches meet, so bark shows on every side. |
| `blocks.cutEnd` | Cut ends | weighted blocks or rule | `follows log` | Blocks for the cut faces of logs, such as where a broken branch ends. |
| `blocks.planks` | Planks | weighted blocks or rule | `oak_planks` | The wood type whose stairs and slabs smooth the trunk: oak_planks gives oak stairs and oak slabs. |
| `blocks.stairs` | Stairs | weighted blocks or rule | `follows planks` | Stair blocks for smoothing the trunk surface. |
| `blocks.slab` | Slabs | weighted blocks or rule | `follows planks` | Slab blocks for smoothing the trunk surface. |
| `blocks.wall` | Walls | weighted blocks or rule | `mud_brick_wall` | Wall blocks for medium-thin branches. |
| `blocks.fence` | Fences | weighted blocks or rule | `oak_fence` | Fence blocks for the thinnest branches. Iron bars look like brambles; mix them with a fence or use them alone. |
| `blocks.gate` | Fence gates | weighted blocks or rule | `oak_fence_gate` | Fence gate blocks for twig hints and branch splits. |
| `blocks.button` | Buttons | weighted blocks or rule | `oak_button` | Button blocks for trunk texture. |
| `blocks.sapling` | Saplings | weighted blocks or rule | `oak_sapling` | Sapling blocks placed on crowded fences inside the foliage. |
| `blocks.deadBush` | Dead bushes | weighted blocks or rule | `dead_bush` | Dead bush blocks placed on crowded fences outside the foliage. |
| `blocks.leaves` | Leaves | weighted blocks or rule | `oak_leaves` | Leaf blocks, with weights for how often each is used and a rule for how they mix. |

### `plantLayers[]`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `plantLayers[].name` | Layer name | text | **needed** | The layer's unique name. It also fixes this layer's random placement, so renaming it moves its plants. |
| `plantLayers[].enabled` | Enabled | `true` / `false` | `true` | Whether this plant layer is used at all. |
| `plantLayers[].treeChance` | Chance per tree | number 0 to 1 (chance) | 1 | Chance that a given seed uses this layer, so only some trees get, say, berries. |
| `plantLayers[].blocks` | Plants | weighted blocks | **needed** | The plants this layer places, with weights for how often each is used. |
| `plantLayers[].chance` | Chance per block | number 0 to 1 (chance) | 0.3 | Chance of planting at each spot that meets this layer's other limits. |
| `plantLayers[].leafDensity` | Leaf density range | `[min, max]` | [0, 1] | Plants only go where the leaf density is between these two values: low for the crown's edge, high for its dense inside. |
| `plantLayers[].height` | Height range | `[min, max]` | [0, 1] | Plants only go between these heights, from 0 (lowest tree block) to 1 (highest). |
| `plantLayers[].side` | Crown side | `any`, `inner`, `onTallPlant`, `outer`, `top`, `underPlants`, `underside` | `any` | Which part of the crown plants may go on: any, top (on top of foliage), underside, underPlants (underside, also below other plants), outer, inner, or onTallPlant (on top of another tall plant). |
| `plantLayers[].nearBranch` | Near branch level | `any` or a level name | `any` | Plants must be near branches of this level; any allows any leaves or branch. |
| `plantLayers[].nearDistance` | Distance from branch | whole number 0 to 8 (blocks) | 2 | How far from that branch level plants may be. |
| `plantLayers[].clumpSize` | Clump size | number 0 to 64 (blocks) | 0 | Size of the noise that groups plants into clumps. 0 scatters them evenly. |
| `plantLayers[].doubleHalf` | Double plant halves | `both`, `bottom`, `top` | `both` | For two-block plants: both places the whole plant; bottom or top places only that half. |
| `plantLayers[].onTop` | On top | weighted blocks | `off` | Placed on every plant of this layer so the two stay together; off for none. |

### `decorators`

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `decorators.pinecones.enabled` | Enabled | `true` / `false` | `false` | Whether pinecones are added. |
| `decorators.pinecones.chance` | Chance per spot | number 0 to 1 (chance) | 0.03 | Chance for each open spot beside a leaf block to get a pinecone. |
| `decorators.pinecones.undersideShare` | Underside share | number 0 to 1 | 0.7 | Share of pinecones hanging under a leaf block rather than on its side. 1 is underneath only. |
| `decorators.pinecones.height` | Height range | `[min, max]` | [0, 1] | Pinecones only go between these heights. |
| `decorators.pinecones.minLevel` | Lowest branch level | whole number 0 to 16 (level number) | 2 | The lowest branch level that holds pinecones. 0 is the trunk, so 2 skips the trunk and main branches. |
| `decorators.pinecones.blocks` | Pinecone blocks | weighted blocks | `spruce_button` | Blocks used as pinecones, usually buttons, with weights. |
| `decorators.vines.enabled` | Enabled | `true` / `false` | `false` | Whether vines are added. |
| `decorators.vines.chance` | Chance per spot | number 0 to 1 (chance) | 0.05 | Chance for each open spot below leaves or logs to start a hanging strand. |
| `decorators.vines.minLength` | Shortest strand | whole number 1 to 32 (blocks) | 2 | Length of the shortest vine strand. |
| `decorators.vines.maxLength` | Longest strand | whole number 1 to 32 (blocks) | 6 | Length of the longest vine strand. |
| `decorators.vines.blocks` | Vine blocks | weighted blocks | `vine` | Blocks used for the strands, such as vines or weeping vines, with weights. |
| `decorators.moss.enabled` | Enabled | `true` / `false` | `false` | Whether moss is added. |
| `decorators.moss.amount` | Amount | number 0 to 1 | 0.2 | How much of the exposed log surface moss covers in half light. |
| `decorators.moss.patchSize` | Patch size | whole number 1 to 16 (blocks) | 3 | Rough width of each moss patch. |
| `decorators.moss.shade` | Follow shade | number 0 to 1 | 0.7 | How much shade adds moss and sun takes it away. 0 ignores light. |
| `decorators.moss.upward` | Prefer upward faces | number 0 to 1 | 0.7 | How strongly moss keeps to logs with an open top, as moss grows where rain lands. 0 ignores direction. |
| `decorators.moss.height` | Height range | `[min, max]` | [0, 1] | Moss only goes between these heights. |
| `decorators.moss.blocks` | Moss blocks | weighted blocks | `moss_block` | Blocks that replace the logs, such as moss blocks, with weights. |
| `decorators.fungus.enabled` | Enabled | `true` / `false` | `false` | Whether fungus is added. |
| `decorators.fungus.trees` | Trees with fungus | number 0 to 1 | 1 | Share of this design's trees that have any fungus. Below 1, some seeds show none. |
| `decorators.fungus.amount` | Amount | number 0 to 1 | 0.06 | How many of the open full faces on the sides of the wood get fungus in half light. |
| `decorators.fungus.shade` | Follow shade | number 0 to 1 | 0.8 | How much shade adds fungus and sun takes it away. 0 ignores light. |
| `decorators.fungus.patchSize` | Patch size | whole number 1 to 16 (blocks) | 3 | Rough width of each group of fungus. |
| `decorators.fungus.height` | Height range | `[min, max]` | [0, 1] | Fungus only goes between these heights. |
| `decorators.fungus.blocks` | Fungus blocks | weighted blocks | `shelf_mushroom` | Blocks on the sides of logs and backs of stairs, with weights. A shelf_mushroom without an age comes out small or big. |
| `decorators.lichen.enabled` | Enabled | `true` / `false` | `false` | Whether lichen is added. |
| `decorators.lichen.trees` | Trees with lichen | number 0 to 1 | 1 | Share of this design's trees that have any lichen. Below 1, some seeds show none. |
| `decorators.lichen.amount` | Amount | number 0 to 1 | 0.12 | How many of the open full faces on the sides and tops of the wood get lichen in half light. |
| `decorators.lichen.shade` | Follow shade | number 0 to 1 | 0.5 | How much shade adds lichen and sun takes it away. 0 ignores light. |
| `decorators.lichen.patchSize` | Patch size | whole number 1 to 16 (blocks) | 4 | Rough width of each patch of lichen. |
| `decorators.lichen.height` | Height range | `[min, max]` | [0, 1] | Lichen only goes between these heights. |
| `decorators.lichen.blocks` | Lichen blocks | weighted blocks | `dead_tube_coral_wall_fan` | Blocks on the sides and tops of logs, with weights: coral wall fans such as dead_tube_coral_wall_fan, or glow_lichen. |

### Bush settings

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `size` | Size | number 1 to 10 (blocks) | 3 | Radius of a bush patch on flat, open ground. |
| `sprawl` | Sprawl | number 0 to 3 | 1 | 0 is one tight patch; higher grows ragged and sends out runners. |
| `coverage` | Coverage | number 0 to 1 (share) | 0.7 | Scales how much of the patch the plant layers fill. |
| `height` | Height | whole number 1 to 3 (blocks) | 2 | Tallest the branches and leaf clumps stand. Plants on top can add one block, up to three. |
| `branches` | Branches | number 0 to 0.4 (share 0 to 0.4) | 0.12 | Share of the patch that starts a clump of twigs for leaves to grow around. |
| `fences` | Fences | number 0 to 1 (share) | 0.15 | Share of those clumps whose wood shows, as fences and gates. |
| `leafAmount` | Leaves | number 0 to 1 (share) | 0.1 | How full the leaves around the twigs are; 0 for none. |

## 25. Cacti

A cactus is one or more stems with arms, all one block thick. It has `"type": "cactus"` and no levels, forces, simple settings, decorators or survival
version. The built-in ones are `saguaro`, `cardon`, `organ_pipe` and `prickly_pear`, in `presets/cacti`.

![Saguaro, cardon and organ pipe](guide-images/cactus-presets.png)

```json
{
  "name": "organ_pipe",
  "type": "cactus",
  "height": 7, "heightVariance": 0.35, "stems": 12, "stemSpread": 3, "arms": 0,
  "blocks": {"log": "cactus"},
  "plantLayers": [
    {"name": "flowers", "blocks": "cactus_flower", "side": "top", "chance": 0.3},
    {"name": "side flowers", "blocks": {"medium_amethyst_bud": 2, "small_amethyst_bud": 1}, "side": "sides", "height": [0.7, 1], "chance": 0.08}
  ]
}
```

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `height` | Height | whole number 1 to 40 (blocks) | 12 | The tallest stem. Arms need at least 3. |
| `heightVariance` | Height variance | number 0 to 0.6 | 0.2 | How much shorter than that a cactus or one of its stems can be. |
| `stems` | Stems | whole number 1 to 20 | 1 | Stems from the ground: 1 for a saguaro, many for an organ pipe. |
| `stemSpread` | Stem spread | number 0 to 8 (blocks) | 0 | How far from the middle the stems stand. Stems may touch. |
| `lean` | Lean | number 0 to 45 (degrees) | 0 | Most a stem leans. |
| `arms` | Arms | whole number 0 to 16 | 4 | Most arms on each stem; each cactus grows its own number. |
| `armsFrom`, `armsTo` | Arms from, Arms to | number 0 to 1 (share of the stem) | 0.35, 0.7 | The part of the stem where arms start. |
| `armReach` | Arm gap | whole number 0 to 6 (blocks) | 1 | Usual gap between a stem and its arms. Some arms stand closer; 0 has them touching. |
| `armRise` | Arm height | number 0.3 to 1.2 (share of the stem) | 0.85 | How high the tallest arms reach; above 1 passes the top of the stem. |
| `offshoots` | Offshoots | number 0 to 1 (chance) | 0.1 | Chance that an arm grows a smaller arm of its own. |
| `droop` | Drooping arms | number 0 to 1 (chance) | 0.05 | Chance that an arm hangs down before it turns up. |
| `diagonal` | Diagonal steps | number 0 to 1 (chance) | 0 | Chance that a stem or arm steps up or down diagonally, with blocks touching only at an edge. 0 keeps every block joined by a face. |

**Prickly pear:** a low cluster is many short stems with a large `lean`, `armReach` 0, some `offshoots` and `diagonal` 1. Its fruit is a layer of
`red_candle` and `sweet_berry_bush[age=3]` on the tips.

![Four prickly pears](guide-images/cactus-prickly-pear.png)

**Body:** `blocks.log`. It can be any block, not only `cactus`. A [block rule](#13-choosing-blocks) by height gives an old cactus a woody foot, as on the
saguaro: `{"rule": "height", "bands": [{"below": 0.05, "block": "acacia_log"}, {"block": "cactus"}]}`. By level, the levels are `stem`, `arm` and `offshoot`.
Walls and fences join to the body beside them, for thin parts such as the foot of a cholla. Where they step diagonally, each reaches an arm toward the other.

**Plant layers** go on one `side`:

- `top` (the default): on the tips, such as `cactus_flower` (Minecraft 1.21.5 or later) or `sea_pickle`.
- `sides`: hanging on the sides, such as `small_amethyst_bud`, `medium_amethyst_bud` or the bigger `amethyst_cluster`, which stay purple. Living coral
  wall fans (`brain_coral_wall_fan` pink, `fire_coral_wall_fan` red, `horn_coral_wall_fan` yellow) work too, but turn gray when a block next to them changes.
  `height` picks the part of each stem and arm, from 0 (foot) to 1 (tip).

In the plugin, cacti have their own list and density. Trees take their places first, then cacti, then bushes. Every stem stands on
the ground below it, so on a slope the stems of one cactus stand at different heights. A cactus is left out where a stem would have no
ground, such as over a pit, or where it would touch something in the way, such as a tree or another cactus; raise the density if too few are left. Exported files are grown for
flat ground: use a **Root depth** of 2 or 3, which carries every stem down.

## 26. Conquest Reforged trees

`shapes.mode` `conquest` builds the same tree from the tree blocks of the Conquest Reforged mod: sloped branches, forks and twig
tips, log pieces in several thicknesses, and bushy leaves. Arbor is made for version 1.7.0 of the mod, for Minecraft 1.21.1. Only
trees have this mode.

![An oak and a spruce, advanced and Conquest Reforged](guide-images/conquest.png)

*Conquest Reforged textures shown with permission.*

```json
{
  "shapes": {"mode": "conquest"},
  "conquest": {"wood": "oak", "leaves": "beech"}
}
```

| Setting | Name in the editor | Value | Default | What it does |
|---|---|---|---|---|
| `conquest.wood` | Wood | one of the woods below | not set | The wood of the whole tree. Pick it by the color of its bark, not by its name. |
| `conquest.leaves` | Leaves | one of the leaves below, or `none` | not set | The leaves of the whole tree. |
| `conquest.leafAmount` | Leaf amount | number 0 to 2 (× multiplier) | 1 | How full the crown is. Lower values are thinner, 2 fills it, and 0 leaves the tree bare. |
| `conquest.twigAmount` | Twig amount | number 0 to 2 (× multiplier) | 1 | How many thin branches carry twigs. Below 1, fewer branch ends split into twigs too, and 0 has no twigs. |

The wood and leaves are never filled in for you, and exporting needs both. Until then the preview shows plain shapes.

**Woods:** `acacia`, `beech`, `birch`, `dark_spruce`, `mossy_acacia`, `mossy_beech`, `mossy_birch`, `mossy_dark_spruce`, `mossy_oak`, `mossy_orange_pine`, `oak`, `orange_pine`. The mossy ones are the same wood with moss on it.

**Leaves:** `acacia`, `ash`, `aspen`, `autumnal_aspen`, `autumnal_beech`, `autumnal_birch`, `autumnal_horse_chestnut`, `autumnal_maple`, `autumnal_oak`, `azalea`, `beech`, `birch`, `bright_autumnal_beech`, `cherry`, `cypress`, `dark_beech`, `dark_deciduous`, `dark_spruce`, `eucalyptus`, `faded_autumnal_beech`, `flowering_azalea`, `horse_chestnut`, `larch`, `light_spruce`, `mangrove`, `maple`, `oak`, `orange_autumnal_larch`, `pine`, `spruce`, `yellow_autumnal_larch`.

- `larch`, its two autumn colors, `dark_spruce` and `light_spruce` have needle boughs. `pine` has clumps of needles, and `birch` and `ash`
  have hanging twigs.
- **What still shapes the tree:** `tree`, `levels`, `leaves`, `shapeControl` and `forces`.
- **Shared with Advanced:** `shapes.impliedRadius`, `impliedLeafSize`, `impliedLeafStrength`, `tipCanopyDensity` and `trimToCanopy`. A
  change here also changes the Advanced tree. If the branches look messy, raise `impliedRadius`, which leaves out the thinnest ones.
- **What is not used:** `blocks`, `plantLayers`, `decorators`, `survival` and the other `shapes` settings. They stay in the design for the other
  modes.
- **Textures:** pick the mod's jar once with **View > Locate Conquest Reforged Jar**. The preview draws simple versions of the mod's
  shapes, so the game looks a little different.
- In the plugin, these trees always stand alive. The [plugin's README](ArborPlugin/README.md#conquest-reforged-trees) covers water and snow.
