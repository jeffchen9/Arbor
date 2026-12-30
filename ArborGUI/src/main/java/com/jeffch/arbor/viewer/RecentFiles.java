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

package com.jeffch.arbor.viewer;

import javax.swing.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

/**
 * The designs opened or saved last, newest first, kept in the user's preferences.
 */
final class RecentFiles {
    private static final int LIMIT = 10;
    private static final String KEY = "recentFiles";

    private final Preferences preferences;

    /**
     * @param preferences Node the list is stored in.
     */
    RecentFiles(Preferences preferences) {
        this.preferences = preferences;
    }

    List<Path> list() {
        return preferences.get(KEY, "").lines().filter(line -> !line.isBlank()).map(Path::of).toList();
    }

    /**
     * Puts a design at the top of the list.
     *
     * @param file Design just opened or saved.
     */
    void add(Path file) {
        List<Path> files = new ArrayList<>(list());
        Path added = file.toAbsolutePath().normalize();
        files.remove(added);
        files.add(0, added);
        store(files);
    }

    /**
     * Whether the design can still be opened; one that cannot is taken off the list.
     *
     * @param file Design on the list.
     */
    boolean stillThere(Path file) {
        if (Files.isRegularFile(file)) {
            return true;
        }
        List<Path> files = new ArrayList<>(list());
        files.remove(file);
        store(files);
        return false;
    }

    void clear() {
        preferences.remove(KEY);
    }

    /**
     * Lists the designs in a menu, followed by Clear list.
     *
     * @param menu Menu to fill, replacing what it holds.
     * @param open Told which design was chosen.
     */
    void fill(JMenu menu, Consumer<Path> open) {
        menu.removeAll();
        List<Path> files = list();
        for (Path file : files) {
            JMenuItem item = new JMenuItem(file.toString());
            item.addActionListener(event -> open.accept(file));
            menu.add(item);
        }
        if (!files.isEmpty()) {
            menu.addSeparator();
        }
        JMenuItem clear = new JMenuItem("Clear list");
        clear.setEnabled(!files.isEmpty());
        clear.addActionListener(event -> clear());
        menu.add(clear);
    }

    private void store(List<Path> files) {
        int kept = Math.min(files.size(), LIMIT);
        String text;
        do {
            text = files.stream().limit(kept--).map(Path::toString).collect(Collectors.joining("\n"));
            // A preference holds only so much text; very long paths push out the oldest.
        } while (text.length() > Preferences.MAX_VALUE_LENGTH);
        preferences.put(KEY, text);
    }
}
