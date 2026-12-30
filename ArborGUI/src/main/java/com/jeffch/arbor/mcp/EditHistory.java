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

import com.jeffch.arbor.preset.PresetDocument;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * The edits made through set_setting and edit_design, kept per file while the server runs, and the undo tool that takes
 * them back.
 */
public final class EditHistory {
    private static final int HISTORY_LIMIT = 50;
    /**
     * Each file's edits through these tools, newest last, kept while the server runs.
     */
    private static final Map<Path, Deque<Edit>> HISTORY = new HashMap<>();

    private EditHistory() {
    }

    /**
     * Saves an edited design and remembers the edit, so {@link #undo} can take it back.
     *
     * @param document Edited design.
     * @param what     What the edit changed, in words.
     */
    static void saved(PresetDocument document, String what) {
        Path file = document.file().toAbsolutePath().normalize();
        String before = ArborTools.read(file);
        if (!document.save()) {
            throw new IllegalArgumentException(file + ": cannot save");
        }
        Deque<Edit> edits = HISTORY.computeIfAbsent(file, key -> new ArrayDeque<>());
        edits.addLast(new Edit(before, ArborTools.read(file), what));
        if (edits.size() > HISTORY_LIMIT) {
            edits.removeFirst();
        }
    }

    /**
     * Takes back the newest edits made through set_setting and edit_design, restoring the file as it was before them.
     * Refuses when the file changed some other way since, such as in the editor, so that change is never lost.
     *
     * @param file  Tree design file.
     * @param steps How many edits to take back.
     */
    static String undo(Path file, long steps) {
        Path key = file.toAbsolutePath().normalize();
        Deque<Edit> edits = HISTORY.getOrDefault(key, new ArrayDeque<>());
        if (edits.isEmpty()) {
            return "nothing to undo: only edits made with set_setting or edit_design since the server started can be undone";
        }
        if (steps < 1 || steps > edits.size()) {
            throw new IllegalArgumentException("steps must be 1 to " + edits.size() + ", the edits that can be undone");
        }
        if (!ArborTools.read(key).equals(edits.peekLast().after())) {
            throw new IllegalArgumentException("the file changed some other way since the last edit, for example in the"
                    + " editor; undo would lose that change, so nothing was undone");
        }
        List<String> undone = new ArrayList<>();
        Edit edit = null;
        for (int i = 0; i < steps; i++) {
            edit = edits.removeLast();
            undone.add(edit.what());
        }
        try {
            Files.writeString(key, edit.before());
        } catch (IOException e) {
            throw new IllegalArgumentException(key + ": cannot write: " + e.getMessage());
        }
        return "undid " + steps + " edit" + (steps == 1 ? "" : "s") + ", newest first:\n" + String.join("\n", undone)
                + "\n" + edits.size() + " more can be undone.";
    }

    /**
     * One saved edit: the file before and after it, and what it changed.
     *
     * @param before File text before the edit.
     * @param after  File text the edit saved.
     * @param what   What the edit changed, in words.
     */
    private record Edit(String before, String after, String what) {
    }
}
