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

package com.jeffch.arbor.viewer.minecraft;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/**
 * Lets the user pick the Minecraft game jar by hand when no usable textures were found: the dialogs, and extracting
 * the jar's block assets in the background. Runs on the Swing thread unless noted.
 */
public final class JarLocator {
    private final JFrame frame;
    private final BiConsumer<Path, Path> extracted;

    /**
     * @param frame     The editor window the dialogs belong to.
     * @param extracted Given the picked jar and its extracted assets, on the extraction thread, to show its textures.
     */
    public JarLocator(JFrame frame, BiConsumer<Path, Path> extracted) {
        this.frame = frame;
        this.extracted = extracted;
    }

    /**
     * Where a game jar usually is on this system, as an example for the user.
     */
    private static String exampleJar() {
        Path example = Path.of("1.21.4", "1.21.4.jar");
        return MinecraftAssets.versionsFolder().orElse(Path.of("versions")).resolve(example).toString();
    }

    /**
     * A dialog message that wraps at a readable width, with blank lines kept as paragraph breaks.
     *
     * @param message Plain text, with {@code \n} for line breaks.
     */
    private static JLabel dialogText(String message) {
        String html = message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
        return new JLabel("<html><body style='width: 380px'>" + html + "</body></html>");
    }

    /**
     * Tells the user that no usable Minecraft textures were found and offers to pick the game jar by hand.
     *
     * @param reason Why found assets could not be loaded, or null when none were found.
     */
    public void offerToLocateJar(String reason) {
        String message = (reason != null ? reason
                : "Arbor could not find an up-to-date Minecraft installation, so the preview shows plain colours "
                + "instead of block textures.")
                + "\n\nYou can locate the Minecraft game jar yourself, for example " + exampleJar()
                + ". Arbor reads only block models and textures from it and "
                + "remembers your choice.\n\nYou can also do this later from View > Locate Minecraft Jar.";
        Object[] choices = {"Locate Jar...", "Continue Without Textures"};
        int picked = JOptionPane.showOptionDialog(frame, dialogText(message), "Minecraft Textures Not Found",
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choices, choices[0]);
        if (picked == 0) {
            locateMinecraftJar();
        }
    }

    /**
     * Asks for a Minecraft game jar and, once its block assets are extracted, shows its textures. The extraction runs
     * in the background, and a file that is not a usable game jar is reported.
     */
    public void locateMinecraftJar() {
        JFileChooser chooser = new JFileChooser();
        MinecraftAssets.versionsFolder().filter(Files::isDirectory).ifPresent(versions -> chooser.setCurrentDirectory(versions.toFile()));
        chooser.setDialogTitle("Locate Minecraft Jar");
        chooser.setFileFilter(new FileNameExtensionFilter("Minecraft game jar (*.jar)", "jar"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path jar = chooser.getSelectedFile().toPath().toAbsolutePath();
        frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        Thread extraction = new Thread(() -> {
            try {
                Path folder = MinecraftAssets.fromJar(jar, MinecraftAssets.cacheFolder());
                extracted.accept(jar, folder);
            } catch (IOException | RuntimeException e) {
                String reason = e.getMessage() == null ? e.toString() : e.getMessage();
                SwingUtilities.invokeLater(() -> {
                    frame.setCursor(null);
                    reportUnusableJar(jar, reason);
                });
            }
        }, "minecraft-jar");
        extraction.setDaemon(true);
        extraction.start();
    }

    /**
     * Asks for the Conquest Reforged jar.
     *
     * @param picked Given the jar once it is known to be that mod's, on the Swing thread.
     */
    public void locateConquestJar(Consumer<Path> picked) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Locate Conquest Reforged Jar");
        chooser.setFileFilter(new FileNameExtensionFilter("Conquest Reforged jar (*.jar)", "jar"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path jar = chooser.getSelectedFile().toPath().toAbsolutePath();
        if (isConquest(jar)) {
            picked.accept(jar);
        } else {
            JOptionPane.showMessageDialog(frame, dialogText("This is not a Conquest Reforged jar:\n" + jar),
                    "Not a Conquest Reforged Jar", JOptionPane.ERROR_MESSAGE);
        }
    }

    static boolean isConquest(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            return zip.getEntry("assets/conquest/textures/block/9_organic/1_wood/beech_log.png") != null;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Explains why a picked file could not be used.
     *
     * @param jar    The picked file.
     * @param reason What went wrong.
     */
    public void reportUnusableJar(Path jar, String reason) {
        JOptionPane.showMessageDialog(frame, dialogText("Arbor could not use this file:\n" + jar + "\n\n" + reason
                        + "\n\nPick the game jar inside your Minecraft versions folder, for example " + exampleJar()
                        + "."),
                "Not a Minecraft Game Jar", JOptionPane.ERROR_MESSAGE);
    }
}
