# Arbor WorldPainter plugin

Adds an Arbor tree layer to WorldPainter. Exporting a world grows its trees where the layer is painted. Slope, wind,
sun, crown shyness and shade all apply.

The layer works with what other layers have already put in the world. A tree is not planted where its trunk would
stand in a solid block or on ground that is gone, and blocks above the ground shade its leaves. Trees that reach across a
region border are placed after the regions on both sides are exported, as WorldPainter does for its own objects. So the
layer should export after the layers whose blocks it must respect.

One layer can hold trees, bushes and cacti, each with their own density. A layer's trees always go in before its cacti and
bushes, also at region borders.

Trees and bushes grow in water too, at any depth, wherever the layer is painted. Fences, stairs, slabs, walls, bars and
leaves under water are waterlogged. Fence gates cannot be, so they become fences there, and plants that cannot live under
water are left out. Cacti stay on dry land, and nothing grows in lava.

Every stem of a cactus stands on the ground below it. A cactus is left out where a stem would have no ground, or where it would
touch something in the way, such as a tree or another cactus. A tree from a layer exported later can still cut through a cactus, so export cactus layers after tree
layers.

Snow accumulation puts snow on the trees, only where the Frost layer is. It lies deepest at the top of the crown and on
the side the wind blows from. Deep snow turns exposed fences to pale oak, walls, stairs and slabs to diorite, and logs to
snow blocks, except on trees whose leaves can decay. The layer should export before Frost, as it does by default. The
layer editor's preview has no Frost, so it shows no snow.

## Conquest Reforged trees

A layer can hold tree designs set to Conquest Reforged, beside other designs. A design whose wood or leaves are not picked yet
cannot be added.

- They always stand alive, and get no moss, fungus or lichen. **Survival-friendly** does not change them.
- Under water, logs and leaves are waterlogged. Sloped branches cannot be, so they become upright log pieces there, and needle
  boughs and hanging twigs are left out.
- Snow lies only on their full logs and full leaf blocks.
- The world must be opened in Minecraft 1.21.1 with the mod installed. They take several times longer to export than other trees.

## Dead trees

**Add dead trees** in the layer's settings turns a share of its planted trees into dead ones, so 10% leaves 1 tree in 10
dead. They come from the layer's own designs, and only exist in the plugin.

| Setting                         | Range | At first | What it does                                                                                                  |
|---------------------------------|-------|----------|---------------------------------------------------------------------------------------------------------------|
| **Dead trees (%)**              | 1-100 | 10       | Share of the layer's trees that are dead                                                                      |
| **Broken branches on the ground** | 0-1 | 0.4      | How many of the broken-off branches lie around the tree. The others are gone                                  |
| **Fungus and moss**             | 0-1   | 0.35     | How much grows on dead trees. Living trees have their own settings                                            |

**More settings** shows the rest:

| Setting                         | Range | At first | What it does                                                                                                  |
|---------------------------------|-------|----------|---------------------------------------------------------------------------------------------------------------|
| **Standing**, **Snapped**, **Uprooted**, **Stump only** | 0-100 | 30, 35, 20, 15 | How the dead trees are split between the four kinds                             |
| **Leaning on other trees (%)**  | 0-100 | 15       | Snapped and uprooted trees caught by a living tree, where one is in reach                                     |
| **Highest break (% of trunk)**  | 5-80  | 40       | A snapped trunk breaks anywhere up to here. A standing one breaks above it, or not at all                     |
| **Trunk breakage**              | 0-1   | 0.3      | Extra breaks along a fallen trunk                                                                             |
| **Branch breakage**             | 0-1   | 0.6      | How many branches have broken off or left only a stub                                                         |
| **With dead leaves (%)**        | 0-100 | 10       | Dead trees that keep some leaves. The badlands biome colors them, so there are none with **Keep the world's biomes** |
| **Dead bushes**                 | 0-1   | 0.25     | How many of the design's plants and leaves turn into dead bushes. The rest are gone                           |

**Remove dead trees** sets them back to 0%.

Fallen trees go in after all standing trees and before cacti and bushes. A tree falls mostly downhill, or with the
layer's wind. A log takes out leaves, plants, fences, gates and buttons in its way, including fences you built. It is left
out where it would run through rock, a building or other trunks. A tree with no direction to fall in stays standing instead.

The soil in torn-out roots is copied from the terrain just under the tree. Sand, gravel and anything else that falls is
skipped, which leaves the roots bare. Survival-friendly layers have wood only: no soil, leaves, dead bushes, moss or fungus.

Shelf mushrooms need Minecraft 26.3. For older versions, set **Fungus and moss** to 0.

Turn off "Plants: remove from invalid blocks" in WorldPainter's export settings. It is on by default and takes tall
grass and ferns out of crowns, with the snow on them. It also deletes cactus blocks that are not on sand or cactus, which can leave
the rest of a cactus floating.

## Build

From the project root, `release.cmd` builds the software jar and `ArborPlugin-<version>.jar`, which includes ArborCore.
Building needs WorldPainter's libraries in the local Maven repository; see WorldPainter's BUILDING.md.

## Test

Start WorldPainter with the plugin from the project root:

```shell
mvnw test -P testWithWorldPainter -pl ArborPlugin -am -DskipTests
```

Java 21 is needed. WorldPainter does not load unsigned plugin jars unless they are signed by its author.
