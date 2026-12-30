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

import com.jeffch.arbor.Main;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * A child Java process that draws one screenshot after another, so only the first has to start Java and read the
 * Minecraft textures. A tree that crashes or hangs it takes down the child and not the MCP server.
 */
public final class RenderWorker {
    /** The command that starts the child. */
    public static final String COMMAND = "render-worker";
    /** Starts each answer, so nothing a graphics driver prints is taken for one. */
    private static final String ANSWER = "arbor-render ";
    private static final long IDLE_NANOS = TimeUnit.MINUTES.toNanos(10);
    /** Workers kept for later; more run only while more pictures are drawn at once. */
    private static final int KEPT = 2;
    private static final ConcurrentLinkedDeque<RenderWorker> IDLE = new ConcurrentLinkedDeque<>();

    private final Process process;
    private final BufferedReader answers;

    /**
     * What a screenshot command ended with.
     *
     * @param code  Its exit code, 0 when it worked.
     * @param error What it printed as errors.
     */
    record Result(int code, String error) {
    }

    private RenderWorker() throws IOException {
        String java = ProcessHandle.current().info().command().orElse("java");
        // The jar's manifest grants native access, but -cp skips the manifest.
        process = new ProcessBuilder(java, "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                Main.class.getName(), COMMAND).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        answers = process.inputReader(StandardCharsets.UTF_8);
    }

    /**
     * Runs a screenshot command in a waiting worker, or a new one when none is free.
     *
     * @param arguments What follows the program name.
     * @param seconds   Time allowed.
     */
    static Result run(List<String> arguments, int seconds) throws IOException, InterruptedException {
        for (RenderWorker waiting = IDLE.pollFirst(); waiting != null; waiting = IDLE.pollFirst()) {
            Result result = waiting.ask(arguments, seconds);
            if (result != null) {
                return result;
            }
            // It ended while it waited, or this tree crashed it: a new one tells which.
        }
        Result result = new RenderWorker().ask(arguments, seconds);
        return result != null ? result : new Result(1, "");
    }

    /** The answer, or null when the process ended without one. */
    private @Nullable Result ask(List<String> arguments, int seconds) throws InterruptedException {
        boolean usable = false;
        try {
            OutputStream requests = process.getOutputStream();
            requests.write((ArborTools.JSON.writeValueAsString(arguments) + "\n").getBytes(StandardCharsets.UTF_8));
            requests.flush();
            String answer = CompletableFuture.supplyAsync(this::answer, task -> Thread.ofPlatform().daemon().start(task))
                    .get(seconds, TimeUnit.SECONDS);
            if (answer == null) {
                return null;
            }
            usable = true;
            return ArborTools.JSON.readValue(answer, Result.class);
        } catch (IOException e) {
            return null;
        } catch (TimeoutException e) {
            throw new IllegalArgumentException("render took longer than " + seconds + " seconds");
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } finally {
            if (usable && IDLE.size() < KEPT) {
                IDLE.addFirst(this);
            } else {
                // Windows keeps the files it has open locked until it has really gone.
                process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private @Nullable String answer() {
        try {
            for (String line = answers.readLine(); line != null; line = answers.readLine()) {
                if (line.startsWith(ANSWER)) {
                    return line.substring(ANSWER.length());
                }
            }
        } catch (IOException e) {
            // The process was stopped, which is the same as its output ending.
        }
        return null;
    }

    /**
     * The child's side: runs one command per line until the input ends or none has come for a while.
     *
     * @param in  Commands, each a JSON list of arguments.
     * @param out Receives one answer per command.
     */
    public static void serve(InputStream in, PrintStream out) {
        PrintStream log = System.err;
        System.setOut(log);
        long[] waitingSince = {System.nanoTime()};
        Thread.ofPlatform().daemon().start(() -> {
            while (true) {
                try {
                    TimeUnit.SECONDS.sleep(30);
                } catch (InterruptedException e) {
                    return;
                }
                synchronized (waitingSince) {
                    if (waitingSince[0] != 0 && System.nanoTime() - waitingSince[0] > IDLE_NANOS) {
                        Runtime.getRuntime().halt(0);
                    }
                }
            }
        });
        BufferedReader requests = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        try {
            for (String line = requests.readLine(); line != null; line = requests.readLine()) {
                synchronized (waitingSince) {
                    waitingSince[0] = 0;
                }
                String[] arguments = ArborTools.JSON.readValue(line, new TypeReference<List<String>>() {
                }).toArray(String[]::new);
                ByteArrayOutputStream errors = new ByteArrayOutputStream();
                PrintStream err = new PrintStream(errors, true, StandardCharsets.UTF_8);
                // OpenGL's own messages go to System.err.
                System.setErr(err);
                int code = Main.run(arguments, new PrintStream(OutputStream.nullOutputStream()), err);
                System.setErr(log);
                String problem = errors.toString(StandardCharsets.UTF_8).lines().filter(said -> !said.startsWith("SLF4J")
                        && !said.startsWith("WARNING")).collect(Collectors.joining(" ")).strip();
                out.print(ANSWER + ArborTools.JSON.writeValueAsString(new Result(code, problem)) + "\n");
                out.flush();
                synchronized (waitingSince) {
                    waitingSince[0] = System.nanoTime();
                }
            }
        } catch (IOException e) {
            // A broken pipe ends the input just as surely as its end does.
        }
    }
}
