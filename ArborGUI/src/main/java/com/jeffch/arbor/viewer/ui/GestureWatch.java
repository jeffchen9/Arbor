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

package com.jeffch.arbor.viewer.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;

/**
 * Knows whether a mouse button is down anywhere in the program, so a whole drag can count as one undo step.
 */
public final class GestureWatch implements AWTEventListener {
    private final Runnable ended;
    private boolean held;

    /**
     * @param ended Runs after the program has handled each button release.
     */
    public GestureWatch(Runnable ended) {
        this.ended = ended;
    }

    @Override
    public void eventDispatched(AWTEvent event) {
        if (event.getID() == MouseEvent.MOUSE_PRESSED) {
            held = true;
        } else if (event.getID() == MouseEvent.MOUSE_RELEASED) {
            held = false;
            // This runs before the component sees the release, so the last of the drag's changes is not in yet.
            SwingUtilities.invokeLater(ended);
        }
    }

    public boolean held() {
        return held;
    }
}
