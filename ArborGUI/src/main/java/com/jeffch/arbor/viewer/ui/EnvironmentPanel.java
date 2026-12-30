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

import com.jeffch.arbor.viewer.ViewerState;

import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * The Environment tab: wind, sun and slope around the previewed tree. They belong to the editor, not the design, so
 * moving them regenerates the tree on the same seed without marking the design changed or writing anything to its
 * file.
 */
public final class EnvironmentPanel extends JPanel {
    static final String HEADING = "Preview only";
    private static final List<String> HEADINGS = List.of("+x", "+x +z", "+z", "-x +z", "-x", "-x -z", "-z", "+x -z");
    private static final Map<String, String> TIPS = Map.of(
            "--wind", "How hard the wind bends the tree, per block grown, like a design's own wind force (about 0.04). "
                    + "0 is calm and keeps the design's own wind.",
            "--wind-direction", "The way the wind blows, seen from above: 0 toward +x, 90 toward +z.",
            "--gust", "How much gusts raise and lower the wind through the tree. 0 is steady wind.",
            "--sun", "Multiplies the pull of the design's force named sun. 1 keeps it as designed; 0 turns it off.",
            "--slope", "Angle of the ground from flat. 0 keeps the design's own ground.",
            "--slope-direction", "The way the slope faces, which is downhill, seen from above: 0 faces +x, so the ground "
                    + "falls toward +x and rises toward -x.");
    private final ViewerState state;
    private final Runnable regenerate;
    private final Map<ViewerState.Setting, JSlider> sliders = new LinkedHashMap<>();
    private final Map<ViewerState.Setting, JLabel> values = new LinkedHashMap<>();
    private boolean resetting;

    /**
     * @param state      Viewer state holding the environment.
     * @param regenerate Asks for a new tree on the same seed.
     */
    public EnvironmentPanel(ViewerState state, Runnable regenerate) {
        super(new BorderLayout());
        this.state = state;
        this.regenerate = regenerate;
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JTextArea heading = UiParts.textBlock(UiParts.MUTED);
        heading.setText(HEADING);
        heading.setBorder(BorderFactory.createEmptyBorder(2, 6, 6, 6));
        heading.setAlignmentX(LEFT_ALIGNMENT);
        body.add(heading);
        for (ViewerState.Setting setting : ViewerState.ENVIRONMENT) {
            body.add(sliderRow(setting));
        }
        JButton reset = new JButton("Reset");
        reset.setToolTipText("Calm, open and flat: no wind, the design's own sun and ground");
        reset.addActionListener(event -> reset());
        body.add(UiParts.row(reset));
        add(body, BorderLayout.NORTH);
    }

    /**
     * One setting's name, slider and value, which set the state as the slider moves.
     *
     * @param state   Viewer state holding the setting.
     * @param setting The setting.
     * @param tip     Tooltip for the whole row.
     * @param quiet   While true, slider moves change nothing.
     * @param changed Told after each move has set the state.
     */
    static SliderRow sliderRow(ViewerState state, ViewerState.Setting setting, String tip, BooleanSupplier quiet,
                               Runnable changed) {
        int steps = steps(setting);
        JSlider slider = new JSlider(0, steps, tick(setting, setting.get().applyAsDouble(state)));
        slider.setPreferredSize(new Dimension(150, slider.getPreferredSize().height));
        JLabel name = new JLabel(setting.label());
        JLabel shown = new JLabel(shown(setting, setting.get().applyAsDouble(state)));
        for (JComponent part : new JComponent[]{name, slider, shown}) {
            part.setToolTipText(tip);
        }
        slider.addChangeListener(event -> {
            if (quiet.getAsBoolean()) {
                return;
            }
            double value = setting.min() + (setting.max() - setting.min()) * slider.getValue() / steps;
            setting.set().accept(state, value);
            shown.setText(shown(setting, value));
            changed.run();
        });
        return new SliderRow(UiParts.row(name, slider, shown), slider, shown);
    }

    /**
     * The slider's moves from one end to the other: one per degree for angles, otherwise 0.001 below a range of 1 and
     * 0.01 from there.
     *
     * @param setting The setting.
     */
    static int steps(ViewerState.Setting setting) {
        double range = setting.max() - setting.min();
        return (int) Math.round(range >= 10 ? range : range / (range < 1 ? 0.001 : 0.01));
    }

    /**
     * The slider position nearest a value.
     *
     * @param setting The setting.
     * @param value   The value.
     */
    static int tick(ViewerState.Setting setting, double value) {
        return (int) Math.round((value - setting.min()) / (setting.max() - setting.min()) * steps(setting));
    }

    /**
     * A value as the tab shows it: angles in degrees, directions with the way they point.
     *
     * @param setting The setting.
     * @param value   The value.
     */
    static String shown(ViewerState.Setting setting, double value) {
        return switch (setting.option()) {
            case "--wind" -> String.format("%.3f", value);
            case "--wind-direction" -> String.format("%.0f° toward %s", value, heading(value));
            case "--slope" -> String.format("%.0f°", value);
            case "--slope-direction" -> String.format("%.0f° faces %s", value, heading(value));
            case "--scene-density" -> String.format("%.0f per 1000 blocks", value);
            case "--scene-roughness" -> String.format("%.0f blocks", value);
            case "--scene-sun-heading" -> String.format("%.0f° toward %s", value, heading(value));
            case "--scene-sun-height" -> String.format("%.0f°", value);
            default -> String.format("%.2f", value);
        };
    }

    /**
     * The nearest of the eight ways along and between the axes, seen from above, such as "+x" or "-x +z".
     *
     * @param degrees Direction: 0 is +x, 90 is +z.
     */
    static String heading(double degrees) {
        return HEADINGS.get(Math.floorMod(Math.round(degrees / 45), HEADINGS.size()));
    }

    /**
     * One setting's name, slider and value.
     *
     * @param setting The setting.
     */
    private JComponent sliderRow(ViewerState.Setting setting) {
        SliderRow row = sliderRow(state, setting, TIPS.get(setting.option()), () -> resetting, regenerate);
        sliders.put(setting, row.slider());
        values.put(setting, row.value());
        return row.row();
    }

    /**
     * Back to calm, open and flat, with one new tree.
     */
    void reset() {
        resetting = true;
        try {
            state.resetEnvironment();
            sliders.forEach((setting, slider) -> {
                slider.setValue(tick(setting, setting.calm()));
                values.get(setting).setText(shown(setting, setting.calm()));
            });
        } finally {
            resetting = false;
        }
        regenerate.run();
    }

    /**
     * A setting's row and the parts of it that show its value.
     *
     * @param row    Name, slider and value in one row.
     * @param slider The slider.
     * @param value  The value as text.
     */
    record SliderRow(JComponent row, JSlider slider, JLabel value) {
    }
}
