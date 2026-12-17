# Arbor: Procedural Voxel Tree Generation

Arbor procedurally generates Minecraft trees from JSON tree designs. It has an editor with a live 3D preview and can export
trees as `.schem`, `.litematic` or structure `.nbt` files.

> Arbor is unfinished. Features, settings and the tree design format may change or
> break between snapshots, and tree designs made now may not load in later versions.

## Features

* Trees grown from tree designs: trunk, branch levels, leaves, forces such as wind, and a crown shape
* Wood drawn with logs, walls, fences, stairs, slabs and other shapes to show thin branches
* Plant layers and decorators (pinecones, vines and moss)
* A Survival mode that uses only blocks a real tree can have
* Editor with Simple and Advanced settings and a textured 3D preview
* Undo, redo and recent files in the editor
* Batch export to Sponge `.schem`, Litematica `.litematic` or vanilla structure `.nbt`

## Getting started

You need the file `Arbor-<version>.jar`, where `<version>` stands for the version number in your file's name, such as `Arbor-1.1.0.jar`, and
[Java 21 or later](https://adoptium.net). The editor also needs a graphics card that supports OpenGL 3.3. The same jar
runs on Windows, macOS and Linux. Nothing else is installed. Put the jar in a folder of its own: exported trees go
in an `exports` folder inside whatever folder you run Arbor from.

Open a terminal in that folder (on Windows, type `cmd` in the folder's address bar) and start the editor:

```
java -jar Arbor-<version>.jar
```

In this and every command below, replace `Arbor-<version>.jar` with your file's real name. Check your Java with
`java -version`; if it is older than 21, install a newer one first. If Java prints a warning about native or unsafe
access, add `--sun-misc-unsafe-memory-access=allow` before `-jar`.

The editor opens with a new tree. To start from another species:

1. Choose **File > New From Preset** and pick a species such as `birch` or `spruce`. The built-in species are inside the jar.
2. Change settings and watch the 3D preview update. **Simple** has a few sliders; **Advanced** has every setting.
3. Choose **File > Save As** to keep the design as a `.json` file, such as `english_oak.json`. Later commands use it.
4. Open the **Export** pane on the right edge, choose the folder, number of trees and format, and press **Export**.

The preview uses block textures from your own Minecraft installation, which Arbor looks for automatically. If none is
found, the editor tells you and lets you pick the game jar yourself, such as `versions/1.21.4/1.21.4.jar` inside the
Minecraft folder (`%APPDATA%\.minecraft` on Windows, `~/Library/Application Support/minecraft` on macOS and
`~/.minecraft` on Linux). You can pick another one at any time with **View > Locate Minecraft Jar**, or point to an
extracted assets folder with `--assets <folder>`. No Minecraft assets are included with Arbor.

## Command line

Run these from the folder with the jar. They use a saved design file, such as the `english_oak.json` from the steps
above. Open the editor with a design:

```
java -jar Arbor-<version>.jar english_oak.json
```

Export trees from a design as `.schem` files, into the `exports` folder:

```
java -jar Arbor-<version>.jar export english_oak.json --count 10 --out exports
```

`--count` is required. Use `--seed <n>` with the editor to start from a particular tree. On macOS and Linux the commands
are the same; a path to a design in another folder works too (`~/trees/oak.json`, or `C:\trees\oak.json` on Windows).

### Export formats

Add `--format schem|litematic|nbt` to the export command, or pick the format in the editor's Export pane. All three hold
the same blocks and block states.

| Format | For | Where the tree lands |
|---|---|---|
| `schem` (default) | Sponge Schematic version 3, as WorldEdit loads | The bottom of the trunk is the paste point |
| `litematic` | The Litematica mod | The bottom of the trunk is the schematic's origin |
| `nbt` | Vanilla structure blocks | The format has no paste point; the structure starts at the tree's lowest corner |

**A vanilla structure block loads at most 48x48x48 blocks.** Arbor still writes larger trees, but a structure block
cannot load them. Loading an `.nbt` tree also places the air around it, replacing what was there.

### Wind, sun and roots

Exported trees always grow on flat ground, even when the design sets `tree.groundNormal`, because a file is pasted
later onto whatever ground is there. The export command can still bend them with wind and sun:

| Option | Effect |
|---|---|
| `--wind <0-0.3>` | Wind strength. The design's own winds take this strength, and a design without wind gets one. Leave it out to keep the design's own wind; `--wind 0` is calm |
| `--wind-direction <degrees>` | Where the wind blows toward, seen from above: 0 is +x, 90 is +z. Default 0. Needs `--wind` |
| `--gust <0-1>` | How much gusts vary the wind through the tree. Default 0.3. Needs `--wind` |
| `--sun <0-5>` | Multiplies the pull of the design's force named `sun`. Default 1 |
| `--root-depth <0-8>` | Continues the trunk's bottom layer this many blocks below the paste point, so the tree can sink into uneven ground. The paste point stays at the trunk base. Default 0 |

```
java -jar Arbor-<version>.jar export english_oak.json --count 10 --wind 0.04 --wind-direction 90 --root-depth 3
```

### Tree libraries

`library` writes the same number of trees at four fixed wind levels, ready to be picked from and turned when pasted:

```
java -jar Arbor-<version>.jar library english_oak.json --variants 20 [--out <folder>] [--data-version <n>] [--format schem|litematic|nbt] [--root-depth <0-8>]
```

`--variants` (1 to 1000) is the number of trees per level. The levels are `calm` (the design's own winds stilled),
`breezy` (0.02), `windy` (0.04) and `gale` (0.08), all blowing toward +x with gusts of 0.3, with the design's own sun.
Files are named `<design>_<level>_001.schem` and so on, each from its own random seed. Each run also writes
`<design>_manifest.json` (or `_manifest2.json` and so on, never replacing one) with an entry per file: `file`,
`species`, `windLevel`, `windStrength`, `windDegrees`, `sunPull`, `seed`, `format`, `dataVersion`, `rootDepth`, the
size in blocks as `width`, `height` and `depth`, and `pasteOffset`, the paste point as `[x, y, z]` from the file's
lowest corner.

The editor's Export pane has the same options. **Use the Environment Preview's wind and sun** (on by default) bakes
that tab's wind and sun into the exported files, never its slope, and **Root depth** is `--root-depth`. Libraries are
made with the `library` command or the `export_library` MCP tool.

### Sample scene

The **Sample scene** section of the Environment Preview pane plants many trees of the design on 128 x 128 blocks of
hilly grass, to judge it in a forest. It uses the tab's slope, wind and sun pull, plus its own settings: **Tree
density** (trees per 1000 blocks), **Terrain roughness**, **Crown shyness**, **Shade**, **Sun direction**, **Sun
height** and **Scene seed**. A scene takes a while to grow, so it is built only when you press **View scene** (with
**Cancel** while it builds); opening the Settings or Export pane, or switching to another design, returns to the single tree. The same scene as a screenshot:

```
java -jar Arbor-<version>.jar view english_oak.json --screenshot forest.png --scene --slope 20 --scene-density 12
```

| Option | Range | Default |
|---|---|---|
| `--scene-density` | 0-40 | 8 |
| `--scene-roughness` | 0-12 blocks | 4 |
| `--scene-shyness` | 0-1 | 0.5 |
| `--scene-shade` | 0-1 | 0.5 |
| `--scene-sun-heading` | 0-360 degrees, 0 is +x | 90 |
| `--scene-sun-height` | 5-90 degrees | 60 |
| `--scene-seed` | any whole number | the tree seed |

`--scene` works with `--wireframe` and `--lighting`, not with `--views`, `--variations`, `--compare`, `--closeup` or
`--leaf-view`. The editor started with `--scene` builds the scene as it opens.

### Editing

**Edit > Undo** (Ctrl+Z) and **Redo** (Ctrl+Y or Ctrl+Shift+Z) cover every change to the design, including Revert and
reloading a file that changed on disk. A whole slider or curve drag is one step. While you are typing a value, Ctrl+Z
only takes back the typing. The last 100 steps are kept until you open another design.

**File > Open Recent** lists the last 10 designs you opened or saved.

A design with settings Arbor does not know, such as a typo or an option from another version, still loads. The editor
lists them above the settings, the command line names them on standard error, and saving keeps them in the file. Values
that are wrong for a known setting are still errors.

## Building trees with an AI assistant

Arbor includes an [MCP](https://modelcontextprotocol.io) server, so an assistant such as Claude can create and refine
tree designs itself. For example, it can build a tree that matches a photo, then check its work with rendered images.

### Connecting

Register the server with your assistant, using the full path to your `Arbor-<version>.jar` and to your Java if it is not on
your `PATH`. The assistant starts the server itself when it needs it; running `java -jar Arbor-<version>.jar mcp` yourself
does not connect anything.

For Claude Code:

```
claude mcp add arbor -- java -jar C:\path\to\Arbor-<version>.jar mcp
```

On macOS or Linux, give the path as `/path/to/Arbor-<version>.jar`.

For Claude Desktop, add this to `claude_desktop_config.json` (on macOS or Linux, give the jar's path as
`/path/to/Arbor-<version>.jar`), then restart Claude Desktop:

```json
{
  "mcpServers": {
    "arbor": {
      "command": "java",
      "args": ["-jar", "C:\\path\\to\\Arbor-<version>.jar", "mcp"]
    }
  }
}
```

### Workflow

1. **Ask for a tree and say where to save it.** For example, attach a photo and write: "Using Arbor, build a tree design
   that matches this photo and save it as `C:\trees\garden_oak.json`." Use a full path: a bare file name is saved in the
   folder the assistant started the server from.
2. **The assistant builds it.** It starts from a bare trunk, looks at the built-in species to learn the format, then
   adds branch levels, leaves, blocks, forces such as sun or wind, and decorators such as moss or vines.
3. **It checks its work.** It renders front, side, three-quarter and top views to compare with the photo, zooms in on
   details such as the trunk base, and reads measurements such as crown width and trunk thickness. It then adjusts a
   few settings at a time and renders again until the tree matches.
4. **It checks other seeds.** Each seed grows a different tree from the same design. The assistant compares several so
   the match is not one lucky seed, and lowers the randomness if the trees differ too much.
5. **Open the design in the editor** to look at it yourself: `java -jar Arbor-<version>.jar C:\trees\garden_oak.json`. The open editor
   updates as the assistant edits the design. If you have unsaved edits of your own, they are kept and the editor says
   the file changed on disk; use **File > Revert** to load the assistant's version.
6. **Export.** Ask the assistant to export a number of trees as `.schem`, `.litematic` or `.nbt` files, or use the
   editor's Export pane.

The assistant can only see the images it renders, not the editor window. Rendered images use up its context, so it
draws small images by default and larger, more detailed ones only when it needs them. If the result is close but not
right, tell it what differs ("the crown should be wider and start lower") rather than starting over.

The tools it uses:

| Tool | What it does |
|---|---|
| `bundled_presets` | Lists the built-in example species |
| `new_design` | Creates a tree design, from a bare trunk or a copy of a built-in species |
| `read_design` | Shows a design's JSON, or a built-in species' as an example |
| `describe_settings` | Lists settings with their unit, range, current value and what they do: the main ones by default, or one section (such as `levels[2]`) or every setting matching a word |
| `set_setting`, `edit_design` | Change settings; `edit_design` also adds and removes levels, forces, leaves, plant layers and decorators, several at once. A change that adds a setting Arbor does not know is refused. The reply says how many blocks changed, so a setting that does nothing shows without a render |
| `generate` | Builds the tree and describes its size, crown, trunk and blocks in numbers, with branches and wood per level, leaf clusters per leaf set and plants per layer |
| `render`, `render_closeup`, `render_variations` | Images of the tree from four sides, of one part up close, and of several seeds side by side, as blocks or as a wireframe of the branches alone, with a key of the levels' colors. `render` can draw just one view |
| `compare` | Images of one setting at several values side by side, or only their numbers, without changing the file |
| `undo` | Takes back the newest edits the assistant made |
| `list_blocks` | Lists the block names your Minecraft version has; edits also warn about names it does not have |
| `block_colors` | Gives blocks' real colors from your Minecraft textures, so blocks are chosen by color rather than by name |
| `export` | Writes trees as `.schem` (default), `.litematic` or `.nbt` files, on flat ground. Optional `wind_strength`, `wind_direction`, `gust` and `sun_pull` bake wind and sun into the files, and `root_depth` continues the trunk below the paste point, as for the `export` command. There are no slope options |
| `export_library` | Writes a tree library, `variants` trees at each of the four wind levels plus a manifest, as the `library` command does, and names the manifest file in its reply |

## Building from source

Most people only need the jar. To build it yourself you need Java 21 or later, either on your `PATH` or set in
`JAVA_HOME`. Maven is not needed: the project includes the Maven wrapper. From the project folder, run:

```
.\mvnw.cmd package
```

On macOS or Linux, use `sh mvnw package`. This runs the tests and builds `ArborGUI/target/Arbor-<version>.jar`, with the
version from `pom.xml`. To build without running the tests, add `-DskipTests`. In the project folder, `.\arbor.cmd` (or `sh arbor.sh`) runs the newest jar built, with the options Java needs, in place of
`java -jar Arbor-<version>.jar`. The design files in the `presets` folder are the built-in species, for example
`.\arbor.cmd export presets/english_oak.json --count 10`.

You can also run Arbor through Maven without building the jar first. Arguments go in `-Dexec.args`:

```
.\mvnw.cmd compile exec:java
.\mvnw.cmd compile exec:java "-Dexec.args=export presets/english_oak.json --count 10 --out exports"
```

## Note

Arbor is under development. If you find a bug, please create an issue.

## Distributing

Arbor is _open source_ software, licensed under the GPL version 3. This means that if you distribute it, original or in
modified form, you must also distribute it (including your changes) as open source under the GPL version 3 (or later).
See the [LICENCE](LICENCE) file for details.
