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

import com.jeffch.arbor.preset.BushSettings;
import com.jeffch.arbor.preset.CactusSettings;
import com.jeffch.arbor.preset.PresetDocument;

import javax.swing.*;
import java.awt.*;
import java.text.DecimalFormat;

import static com.jeffch.arbor.viewer.ui.UiParts.capped;

/**
 * The top of the Bush or Cactus tab: the shape of the patch or cactus. Its blocks and plant layers follow, edited as a
 * tree's are.
 */
final class BushPanel extends JPanel {
    private final PresetDocument document;
    private final Runnable edited;

    BushPanel(PresetDocument document, Runnable edited) {
        this.document = document;
        this.edited = edited;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setAlignmentX(LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        if (document.preset().tree().cactus() instanceof CactusSettings cactus) {
            addSliders(cactus);
        } else if (document.preset().tree().bush() instanceof BushSettings bush) {
            addSliders(bush);
        }
    }

    private void addSliders(BushSettings bush) {
        add(slider("size", 1, 10, bush.size(), 10));
        add(slider("sprawl", 0, 3, bush.sprawl(), 100));
        add(slider("coverage", 0, 1, bush.coverage(), 100));
        add(slider("height", 1, 3, bush.height(), 1));
        add(slider("branches", 0, 0.4, bush.branches(), 100));
        add(slider("fences", 0, 1, bush.fences(), 100));
        add(slider("leafAmount", 0, 1, bush.leafAmount(), 100));
    }

    private void addSliders(CactusSettings cactus) {
        add(slider("height", 1, 40, cactus.height(), 1));
        add(slider("heightVariance", 0, 0.6, cactus.heightVariance(), 100));
        add(slider("stems", 1, 20, cactus.stems(), 1));
        add(slider("stemSpread", 0, 8, cactus.stemSpread(), 10));
        add(slider("lean", 0, 45, cactus.lean(), 1));
        add(slider("arms", 0, 16, cactus.arms(), 1));
        add(slider("armsFrom", 0, 1, cactus.armsFrom(), 100));
        add(slider("armsTo", 0, 1, cactus.armsTo(), 100));
        add(slider("armReach", 0, 6, cactus.armReach(), 1));
        add(slider("armRise", 0.3, 1.2, cactus.armRise(), 100));
        add(slider("offshoots", 0, 1, cactus.offshoots(), 100));
        add(slider("droop", 0, 1, cactus.droop(), 100));
        add(slider("diagonal", 0, 1, cactus.diagonal(), 100));
    }

    private JComponent slider(String path, double low, double high, double current, int steps) {
        DecimalFormat format = new DecimalFormat("0.###");
        JSlider slider = new JSlider((int) Math.round(low * steps), (int) Math.round(high * steps),
                (int) Math.round(Math.clamp(current, low, high) * steps));
        JLabel value = new JLabel(format.format(current));
        slider.addChangeListener(event -> {
            double chosen = slider.getValue() / (double) steps;
            value.setText(format.format(chosen));
            document.setNumber(path, chosen);
            edited.run();
        });
        JPanel title = new JPanel(new BorderLayout());
        JLabel name = new JLabel(SettingNames.of(path));
        title.add(name, BorderLayout.WEST);
        title.add(value, BorderLayout.EAST);
        JPanel row = new JPanel(new BorderLayout());
        row.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        row.add(title, BorderLayout.NORTH);
        row.add(slider, BorderLayout.CENTER);
        return capped(row);
    }
}
