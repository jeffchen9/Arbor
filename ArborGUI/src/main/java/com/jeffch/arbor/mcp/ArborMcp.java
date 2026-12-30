/*
 *     Arbor: Procedural Voxel Tree Generation.
 *     Copyright (C) 2026  Jeff Chen
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.jeffch.arbor.mcp;

import com.jeffch.arbor.export.BatchExporter;
import com.jeffch.arbor.export.LibraryOptions;
import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.viewer.ViewerState;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The MCP server behind {@code arbor mcp}: Arbor's tools over standard input and output, so an AI assistant can build
 * a tree that matches a picture. The descriptions are what the model reads, so they carry the whole workflow; all of
 * the wording is in {@code mcp.txt} beside this class's resources.
 */
public final class ArborMcp {
    private static final McpJsonMapper MAPPER = McpJsonDefaults.getMapper();
    private static final tools.jackson.databind.ObjectMapper JSON = new tools.jackson.databind.ObjectMapper();
    private static final Map<String, String> WORDS = load();
    static final String INSTRUCTIONS = words("instructions");
    private static final String STRING = "\"type\":\"string\"";
    private static final String INTEGER = "\"type\":\"integer\"";
    private static final String BOOLEAN = "\"type\":\"boolean\"";
    private static final String FILE = property("file", STRING);
    private static final String SEED = property("seed", INTEGER);
    private static final String HIGH_DETAIL = property("high_detail", BOOLEAN);
    private static final String SURVIVAL = property("survival", BOOLEAN);
    private static final int PREVIEW_SIDE = 1024;
    private static final String WIREFRAME = property("wireframe", BOOLEAN);
    private static final String ROOT_DEPTH = property("root_depth", INTEGER + ",\"minimum\":0,\"maximum\":"
            + BatchExporter.MAX_ROOT_DEPTH);
    /**
     * The picture options the image tools share: the leaf density cloud, then wind, sun and slope around the tree.
     */
    private static final String PICTURE = property("leaf_view", STRING + ",\"enum\":[\"isolate\",\"dim\",\"colors\"]")
            + "," + property("leaf_levels", STRING)
            + "," + property("leaf_threshold", "\"type\":\"number\",\"minimum\":0,\"maximum\":0.95")
            + "," + property("leaf_opacity", "\"type\":\"number\",\"minimum\":0.05,\"maximum\":6")
            + ViewerState.ENVIRONMENT.stream().map(setting -> "," + property(setting.parameter(),
                    "\"type\":\"number\",\"minimum\":" + setting.min() + ",\"maximum\":" + setting.max()))
            .collect(java.util.stream.Collectors.joining());
    private static final List<String> REQUIRED = List.of("file", "changes", "save_to");

    private ArborMcp() {
    }

    /**
     * Reads {@code mcp.txt}: each "== key" line starts a text, whose following lines are joined with spaces; lines
     * starting with # are skipped.
     */
    private static Map<String, String> load() {
        try (InputStream in = ArborMcp.class.getResourceAsStream("/mcp.txt")) {
            Map<String, String> words = new HashMap<>();
            String key = null;
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.startsWith("== ")) {
                    key = line.substring(3).strip();
                    words.put(key, "");
                } else if (key != null && !line.isBlank() && !line.startsWith("#")) {
                    words.merge(key, line.strip(), (a, b) -> a.isEmpty() ? b : a + " " + b);
                }
            }
            return words;
        } catch (IOException | NullPointerException e) {
            throw new IllegalStateException("cannot read mcp.txt", e);
        }
    }

    /**
     * One text from {@code mcp.txt}.
     *
     * @param key Its key.
     */
    static String words(String key) {
        String words = WORDS.get(key);
        if (words == null) {
            throw new IllegalStateException("mcp.txt has no text for " + key);
        }
        return words;
    }

    /**
     * A schema property shared by several tools, described by its bare key in {@code mcp.txt}.
     *
     * @param name   Property name.
     * @param schema The property's schema members other than its description.
     */
    private static String property(String name, String schema) {
        return member(name, schema, words(name));
    }

    /**
     * A schema property of one tool, described by "tool.name" in {@code mcp.txt}.
     *
     * @param tool   Tool name.
     * @param name   Property name.
     * @param schema The property's schema members other than its description.
     */
    private static String property(String tool, String name, String schema) {
        return member(name, schema, words(tool + "." + name));
    }

    private static String member(String name, String schema, String description) {
        return "\"" + name + "\":{" + (schema.isEmpty() ? "" : schema + ",") + "\"description\":"
                + JSON.writeValueAsString(description) + "}";
    }

    /**
     * Serves requests until the input ends.
     *
     * @param in  Requests, one JSON-RPC message per line.
     * @param out Responses; nothing else may be written here.
     */
    public static void serve(InputStream in, OutputStream out) {
        CountDownLatch ended = new CountDownLatch(1);
        // The SDK keeps reading on its own thread, so the end of input is the signal to shut down.
        // A broken pipe ends the input just as surely as its end does.
        InputStream watched = new FilterInputStream(in) {
            @Override
            public int read() throws IOException {
                try {
                    return ended(super.read());
                } catch (IOException e) {
                    ended.countDown();
                    throw e;
                }
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                try {
                    return ended(super.read(buffer, offset, length));
                } catch (IOException e) {
                    ended.countDown();
                    throw e;
                }
            }

            private int ended(int read) {
                if (read < 0) {
                    ended.countDown();
                }
                return read;
            }
        };
        McpSyncServer server = McpServer.sync(new StdioServerTransportProvider(MAPPER, watched, out))
                .serverInfo("arbor", "1")
                .instructions(INSTRUCTIONS)
                .capabilities(McpSchema.ServerCapabilities.builder().tools(true).build())
                .tools(tools())
                .build();
        try {
            ended.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        server.closeGracefully();
    }

    private static List<SyncToolSpecification> tools() {
        String fraction = "\"type\":\"number\",\"minimum\":0,\"maximum\":1";
        String views = STRING + ",\"enum\":[\"front\",\"side\",\"three-quarter\",\"top\"]";
        return List.of(
                tool("bundled_presets", "", args -> ArborTools.bundledPresets()),
                tool("new_design", property("new_design", "template", STRING) + "," + FILE,
                        args -> ArborTools.newDesign(args.get("template") == null ? null : text(args, "template"),
                                file(args))),
                tool("describe_settings", FILE + "," + property("describe_settings", "section", STRING) + ","
                                + property("describe_settings", "search", STRING),
                        args -> ArborTools.describeSettings(file(args), optional(args, "section"),
                                optional(args, "search"))),
                tool("read_design", property("read_design", "file", STRING), args -> ArborTools.readDesign(file(args))),
                tool("set_setting", FILE + "," + property("set_setting", "path", STRING) + ","
                                + property("set_setting", "json", "") + "," + SEED,
                        args -> ArborTools.setSetting(file(args), text(args, "path"), text(args, "json"), seed(args))),
                tool("edit_design", FILE + "," + property("edit_design", "changes",
                                "\"type\":\"array\",\"items\":{\"type\":\"object\"}") + "," + SEED,
                        args -> ArborTools.editDesign(file(args), text(args, "changes"), seed(args))),
                tool("validate", FILE, args -> ArborTools.validate(file(args))),
                tool("generate", FILE + "," + SEED + "," + SURVIVAL, args -> ArborTools.generate(shown(args), seed(args))),
                image("render", FILE + "," + SEED + "," + property("render", "view", views) + "," + HIGH_DETAIL + ","
                        + WIREFRAME + "," + PICTURE + "," + SURVIVAL, args -> {
                    Path file = shown(args);
                    long seed = seed(args);
                    String view = optional(args, "view");
                    // One view is the close-up whose window is the whole tree.
                    List<String> leaves = picture(args);
                    byte[] image = view == null ? ArborTools.render(file, seed, highDetail(args), wireframe(args), leaves)
                            : ArborTools.renderCloseup(file, seed, view, new double[]{0, 1, 0, 1}, highDetail(args),
                            wireframe(args), leaves);
                    String shown = view == null ? words("render.reply")
                            : words("render.one").formatted(Character.toUpperCase(view.charAt(0)) + view.substring(1));
                    return CallToolResult.builder()
                            .addContent(png(image))
                            .addTextContent(shown + " " + ArborTools.generate(file, seed))
                            .build();
                }),
                image("render_display", FILE + "," + property("render_display", "save_to", STRING) + "," + SEED + ","
                        + property("render_display", "view", STRING + ",\"enum\":[\"front\",\"side\"]") + ","
                        + property("render_display", "pixels_per_block", INTEGER) + ","
                        + property("render_display", "transparent", BOOLEAN) + "," + SURVIVAL, args -> {
                    Path saveTo = Path.of(text(args, "save_to")).toAbsolutePath();
                    if (!saveTo.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
                        throw new IllegalArgumentException("save_to must end in .png");
                    }
                    byte[] image = ArborTools.renderDisplay(shown(args), saveTo, seed(args),
                            args.get("view") == null ? "front" : text(args, "view"), whole(args, "pixels_per_block", 32),
                            Boolean.TRUE.equals(args.get("transparent")));
                    String name = saveTo.getFileName().toString();
                    Path info = saveTo.resolveSibling(name.substring(0, name.length() - 4) + ".json");
                    return CallToolResult.builder()
                            .addContent(png(preview(image)))
                            .addTextContent("Saved " + saveTo + " and " + info + ": " + ArborTools.read(info))
                            .build();
                }),
                image("render_closeup", FILE + "," + SEED + ","
                        + property("render_closeup", "view", views) + ","
                        + property("render_closeup", "bottom", fraction) + ","
                        + property("render_closeup", "top", fraction) + ","
                        + property("render_closeup", "left", fraction) + ","
                        + property("render_closeup", "right", fraction) + "," + HIGH_DETAIL + "," + WIREFRAME + ","
                        + PICTURE + "," + SURVIVAL, args -> {
                    Object view = args.get("view");
                    double[] region = {number(args, "bottom", 0), number(args, "top", 1), number(args, "left", 0),
                            number(args, "right", 1)};
                    return CallToolResult.builder()
                            .addContent(png(ArborTools.renderCloseup(shown(args), seed(args),
                                    view == null ? "front" : text(args, "view"), region, highDetail(args), wireframe(args),
                                    picture(args))))
                            .build();
                }),
                image("render_variations", FILE + "," + property("render_variations", "seed", INTEGER) + ","
                        + property("render_variations", "count", INTEGER) + "," + HIGH_DETAIL + "," + WIREFRAME + ","
                        + PICTURE + "," + SURVIVAL, args -> {
                    Path file = shown(args);
                    long seed = seed(args);
                    long count = whole(args, "count", 4);
                    return CallToolResult.builder()
                            .addContent(png(ArborTools.renderVariations(file, seed, count, highDetail(args),
                                    wireframe(args), picture(args))))
                            .addTextContent(ArborTools.variationsSummary(file, seed, count))
                            .build();
                }),
                image("compare", FILE + "," + property("compare", "path", STRING) + ","
                        + property("compare", "values", "\"type\":\"array\"") + "," + SEED + "," + HIGH_DETAIL + ","
                        + WIREFRAME + "," + PICTURE + "," + property("compare", "numbers_only", BOOLEAN) + "," + SURVIVAL, args -> {
                    ToolRenderer.Comparison comparison = ArborTools.compare(shown(args), text(args, "path"),
                            text(args, "values"), seed(args), highDetail(args), wireframe(args),
                            Boolean.TRUE.equals(args.get("numbers_only")), picture(args));
                    CallToolResult.Builder reply = CallToolResult.builder();
                    if (comparison.png() != null) {
                        reply.addContent(png(comparison.png()));
                    }
                    return reply.addTextContent(comparison.summary()).build();
                }),
                tool("undo", FILE + "," + property("undo", "steps", INTEGER),
                        args -> ArborTools.undo(file(args), whole(args, "steps", 1))),
                tool("list_blocks", property("list_blocks", "text", STRING),
                        args -> ArborTools.listBlocks(args.get("text") == null ? "" : text(args, "text"))),
                tool("block_colors", property("block_colors", "text", STRING),
                        args -> ArborTools.blockColors(text(args, "text"))),
                tool("list_biomes", property("list_biomes", "text", STRING),
                        args -> ArborTools.listBiomes(args.get("text") == null ? "" : text(args, "text"))),
                tool("export", FILE + "," + property("export", "count", INTEGER) + ","
                                + property("export", "folder", STRING) + "," + property("export", "format", STRING)
                                + TreeExports.EXPORTED.stream().map(setting -> "," + property("export", setting.parameter(),
                                "\"type\":\"number\",\"minimum\":" + setting.min() + ",\"maximum\":"
                                        + (setting.parameter().equals("sun_pull") ? TreeExports.EXPORT_SUN[1]
                                        : setting.max()))).collect(java.util.stream.Collectors.joining())
                                + "," + ROOT_DEPTH,
                        args -> ArborTools.export(file(args), whole(args, "count", 0), folder(args),
                                optional(args, "format"), numbers(args, TreeExports.EXPORTED),
                                whole(args, "root_depth", 0))),
                tool("export_library", FILE + "," + property("export_library", "variants", INTEGER
                                + ",\"minimum\":1,\"maximum\":" + LibraryOptions.MAX_VARIANTS) + ","
                                + property("export_library", "folder", STRING) + ","
                                + property("export_library", "format", STRING) + "," + ROOT_DEPTH,
                        args -> ArborTools.exportLibrary(file(args), whole(args, "variants", 0), folder(args),
                                optional(args, "format"), whole(args, "root_depth", 0))));
    }

    /**
     * One tool whose answer is text, described by its name in {@code mcp.txt}. Any problem becomes an error result, so
     * the server keeps running.
     *
     * @param name       Tool name.
     * @param properties The input schema's properties, as JSON members.
     * @param call       The tool's work.
     */
    private static SyncToolSpecification tool(String name, String properties,
                                              Function<Map<String, Object>, String> call) {
        return image(name, properties, args -> CallToolResult.builder().addTextContent(call.apply(args)).build());
    }

    /**
     * One tool whose answer is built by the tool itself, such as an image, described by its name in {@code mcp.txt}.
     *
     * @param name       Tool name.
     * @param properties The input schema's properties, as JSON members.
     * @param call       The tool's work.
     */
    private static SyncToolSpecification image(String name, String properties,
                                               Function<Map<String, Object>, CallToolResult> call) {
        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder(name, MAPPER, schema(properties)).description(words(name)).build())
                .callHandler((exchange, request) -> answer(() -> call.apply(request.arguments())))
                .build();
    }

    /**
     * A picture no larger than {@value #PREVIEW_SIDE} pixels either way, so a large one does not flood the reply.
     */
    private static byte[] preview(byte[] png) {
        try {
            java.awt.image.BufferedImage full = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
            double scale = (double) PREVIEW_SIDE / Math.max(full.getWidth(), full.getHeight());
            if (scale >= 1) {
                return png;
            }
            java.awt.image.BufferedImage small = new java.awt.image.BufferedImage(
                    Math.max(1, (int) (full.getWidth() * scale)), Math.max(1, (int) (full.getHeight() * scale)),
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = small.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(full, 0, 0, small.getWidth(), small.getHeight(), null);
            g.dispose();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(small, "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("cannot make a preview: " + e.getMessage());
        }
    }

    private static McpSchema.ImageContent png(byte[] png) {
        return McpSchema.ImageContent.builder(Base64.getEncoder().encodeToString(png), "image/png").build();
    }

    /**
     * An input schema; the preset file is required wherever a tool takes one. An export left without a count is
     * refused by the tool itself.
     *
     * @param properties The schema's properties, as JSON members.
     */
    private static String schema(String properties) {
        List<String> required = REQUIRED.stream().filter(key -> properties.contains("\"" + key + "\":{"))
                .map(key -> "\"" + key + "\"").toList();
        return "{\"type\":\"object\"," + (required.isEmpty() ? "" : "\"required\":" + required + ",")
                + "\"properties\":{" + properties + "}}";
    }

    /**
     * Runs a tool, turning any problem into an error result so the server keeps running. A runaway tree can overflow
     * the stack or run out of memory; that too must still get an answer.
     *
     * @param work The tool's work.
     */
    private static CallToolResult answer(Supplier<CallToolResult> work) {
        try {
            return work.get();
        } catch (RuntimeException e) {
            return error(String.valueOf(e.getMessage()));
        } catch (StackOverflowError | OutOfMemoryError e) {
            return error(words("error.runaway"));
        }
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder().addTextContent(message).isError(true).build();
    }

    /**
     * An argument as text. Anything other than a string, such as a JSON object for set_setting, is written as JSON.
     *
     * @param args Tool arguments.
     * @param key  Argument name.
     */
    private static String text(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            throw new IllegalArgumentException(words("error.required").formatted(key));
        }
        return value instanceof String string ? string : JSON.writeValueAsString(value);
    }

    private static String optional(Map<String, Object> args, String key) {
        return args.get(key) == null ? null : text(args, key);
    }

    private static Path file(Map<String, Object> args) {
        return Path.of(text(args, "file"));
    }

    /**
     * The output folder argument, or null for the tool's default.
     *
     * @param args Tool arguments.
     */
    private static Path folder(Map<String, Object> args) {
        return args.get("folder") == null ? null : Path.of(text(args, "folder"));
    }

    /**
     * A whole-number argument, refused rather than rounded or wrapped when it is anything else.
     *
     * @param args     Tool arguments.
     * @param key      Argument name.
     * @param fallback Value when it is left out.
     */
    private static long whole(Map<String, Object> args, String key, long fallback) {
        Object value = args.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof Integer || value instanceof Long || value instanceof java.math.BigInteger)) {
            throw new IllegalArgumentException(words("error.whole").formatted(key));
        }
        try {
            return ((Number) value) instanceof java.math.BigInteger big ? big.longValueExact() : ((Number) value).longValue();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(words("error.too_large").formatted(key));
        }
    }


    /**
     * A number argument.
     *
     * @param args     Tool arguments.
     * @param key      Argument name.
     * @param fallback Value when it is left out.
     */
    private static double number(Map<String, Object> args, String key, double fallback) {
        Object value = args.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(words("error.number").formatted(key));
        }
        return number.doubleValue();
    }

    private static boolean wireframe(Map<String, Object> args) {
        return Boolean.TRUE.equals(args.get("wireframe"));
    }

    /**
     * The screenshot options for the leaf cloud and environment arguments, checked against the design and their ranges.
     *
     * @param args Tool arguments.
     */
    private static List<String> picture(Map<String, Object> args) {
        List<String> options = new java.util.ArrayList<>(ToolRenderer.leafOptions(file(args), optional(args, "leaf_view"),
                optional(args, "leaf_levels"),
                args.get("leaf_threshold") == null ? null : number(args, "leaf_threshold", 0),
                args.get("leaf_opacity") == null ? null : number(args, "leaf_opacity", 0)));
        options.addAll(ToolRenderer.environmentOptions(numbers(args, ViewerState.ENVIRONMENT)));
        return options;
    }

    /**
     * The environment settings' arguments that were given, by parameter name.
     *
     * @param args     Tool arguments.
     * @param settings Settings to read.
     */
    private static Map<String, Double> numbers(Map<String, Object> args, List<ViewerState.Setting> settings) {
        Map<String, Double> given = new HashMap<>();
        for (ViewerState.Setting setting : settings) {
            if (args.get(setting.parameter()) != null) {
                given.put(setting.parameter(), number(args, setting.parameter(), 0));
            }
        }
        return given;
    }

    /**
     * The design a viewing tool looks at: the file itself, or with {@code survival} a temporary copy switched to
     * survival mode, so the file stays as it is.
     */
    private static Path shown(Map<String, Object> args) {
        Path file = file(args);
        if (!Boolean.TRUE.equals(args.get("survival"))) {
            return file;
        }
        PresetDocument document = ArborTools.open(file);
        document.setText("shapes.mode", "survival");
        try {
            Path copy = Files.createTempFile("arbor-survival-", ".json");
            copy.toFile().deleteOnExit();
            if (!document.saveAs(copy)) {
                throw new IllegalArgumentException("cannot write a survival copy of the design");
            }
            return copy;
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot write a survival copy of the design: " + e.getMessage());
        }
    }

    private static boolean highDetail(Map<String, Object> args) {
        return Boolean.TRUE.equals(args.get("high_detail"));
    }

    private static long seed(Map<String, Object> args) {
        return whole(args, "seed", 1);
    }
}
