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

import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.LevelPreset;
import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.preset.SettingField;
import tools.jackson.databind.JsonNode;

import javax.swing.*;
import java.awt.*;
import java.text.DecimalFormat;
import java.util.*;
import java.util.List;
import java.util.function.*;

import static com.jeffch.arbor.viewer.ui.SettingsPanel.*;
import static com.jeffch.arbor.viewer.ui.UiParts.*;
import static java.awt.Component.LEFT_ALIGNMENT;

/**
 * The settings editor's row for each setting: its name and reset button, then the control its kind calls for, from
 * number boxes with sliders to curves, vectors, ranges and the base value with its randomness and profile panes. Runs
 * on the Swing thread.
 */
final class FieldControls {
    private static final double NEW_LIMIT = 64;
    private static final double PRECISION = 10_000;
    private static final int ICON_SIZE = 14;
    private static final String CROWN_RADIUS = "shapeControl.radius";
    /**
     * Level settings whose profile runs along the branch itself; the rest run along the parent it grows on.
     */
    private static final String ALONG_OWN_BRANCH = "levels\\[\\d+]\\.(shape|noise|path|forces|jink)\\..*";
    private static final String RELATIVE_RADIUS = "shapeControl.relativeRadius";
    private static final List<ProfileShape> PROFILE_SHAPES = List.of(
            new ProfileShape("Flat", "No change anywhere", s -> null),
            new ProfileShape("Taper", "Full at the base, less toward the tip", s -> new double[][]{{0, 1}, {1, 1 - s}}),
            new ProfileShape("Grow", "Less at the base, full at the tip", s -> new double[][]{{0, 1 - s}, {1, 1}}),
            new ProfileShape("Bulge", "Full in the middle, less at both ends",
                    s -> new double[][]{{0, 1 - s}, {0.5, 1}, {1, 1 - s}}),
            new ProfileShape("Pinch", "Less in the middle, full at both ends",
                    s -> new double[][]{{0, 1}, {0.5, 1 - s}, {1, 1}}));

    private final PresetDocument document;
    private final BlockRuleEditor ruleEditor;
    private final BlockPickers blocks;
    private final Set<String> expanded;
    private final List<Runnable> refreshers;
    private final DoubleSupplier treeSize;
    private final Consumer<double[][]> profileShown;
    private final Runnable edited;
    private final Consumer<Runnable> structuralLater;

    /**
     * @param document        Preset being edited.
     * @param ruleEditor      Makes the block type controls.
     * @param blocks          Makes the weighted block lists.
     * @param expanded        Ids of the open sections and panes, kept across redraws.
     * @param refreshers      Run after every edit to bring the rows up to date; cleared on each rebuild.
     * @param treeSize        The current tree's height over its size scale, or 0 when there is no tree yet.
     * @param profileShown    Told the crown profile being previewed.
     * @param edited          Told after an edit that keeps the same rows.
     * @param structuralLater Runs an edit that changes which rows exist, after the current event.
     */
    FieldControls(PresetDocument document, BlockRuleEditor ruleEditor, BlockPickers blocks, Set<String> expanded,
                  List<Runnable> refreshers, DoubleSupplier treeSize, Consumer<double[][]> profileShown, Runnable edited,
                  Consumer<Runnable> structuralLater) {
        this.document = document;
        this.ruleEditor = ruleEditor;
        this.blocks = blocks;
        this.expanded = expanded;
        this.refreshers = refreshers;
        this.treeSize = treeSize;
        this.profileShown = profileShown;
        this.edited = edited;
        this.structuralLater = structuralLater;
    }

    /**
     * A slider beside the spinner, then three equal slots for the reset, randomness and profile buttons. A slot stays
     * empty when the setting has no such button, so the number boxes of every row line up. A guard stops the slider's
     * coarser steps rewriting a typed value.
     *
     * @param spinner Number box the slider follows.
     * @param scale   Maps slider positions to values.
     * @param random  The dice button, or null for a setting without variance.
     * @param profile The chart button, or null for a setting without a profile.
     * @param reset   The reset button, or null to leave its slot empty.
     */
    private static JPanel withSlider(JSpinner spinner, SliderScale scale, JToggleButton random, JToggleButton profile,
                                     JButton reset) {
        double current = ((Number) spinner.getValue()).doubleValue();
        JSlider slider = new JSlider(0, SliderScale.TICKS, scale.tickOf(current));
        Hashtable<Integer, JLabel> labels = new Hashtable<Integer, JLabel>();
        DecimalFormat format = new DecimalFormat("0.####");
        for (double mark : scale.marks()) {
            JLabel label = new JLabel(format.format(mark));
            label.setFont(label.getFont().deriveFont(label.getFont().getSize2D() - 2));
            labels.put(scale.tickOf(mark), label);
        }
        slider.setLabelTable(labels);
        slider.setPaintLabels(true);
        boolean[] syncing = {false};
        slider.addChangeListener(event -> {
            if (!syncing[0]) {
                syncing[0] = true;
                spinner.setValue(scale.valueAt(slider.getValue()));
                syncing[0] = false;
            }
        });
        spinner.addChangeListener(event -> {
            if (!syncing[0]) {
                syncing[0] = true;
                slider.setValue(scale.tickOf(((Number) spinner.getValue()).doubleValue()));
                syncing[0] = false;
            }
        });
        spinner.setPreferredSize(new Dimension(90, spinner.getPreferredSize().height));
        JPanel row = new JPanel(new BorderLayout(4, 0));
        row.add(slider, BorderLayout.CENTER);
        // Kept at the top so the taller labelled slider does not stretch the number box.
        JPanel spinnerHolder = new JPanel(new BorderLayout());
        // The slots are as wide as an icon button and as tall as the number box.
        JPanel buttons = new JPanel(new GridLayout(1, 3, 2, 0));
        for (AbstractButton button : new AbstractButton[]{reset, random, profile}) {
            buttons.add(button != null ? button : new JPanel());
        }
        int slot = small(new JButton(new FlatSVGIcon("icons/dice.svg", ICON_SIZE, ICON_SIZE))).getPreferredSize().width;
        buttons.setPreferredSize(new Dimension(3 * slot + 4, spinner.getPreferredSize().height));
        JPanel boxAndButtons = new JPanel(new BorderLayout(2, 0));
        boxAndButtons.add(spinner, BorderLayout.CENTER);
        boxAndButtons.add(buttons, BorderLayout.EAST);
        spinnerHolder.add(boxAndButtons, BorderLayout.NORTH);
        row.add(spinnerHolder, BorderLayout.EAST);
        return row;
    }

    private static double number(JSpinner spinner) {
        return ((Number) spinner.getValue()).doubleValue();
    }

    /**
     * A label with its JSON key shown faintly beside it.
     *
     * @param name Human name.
     * @param key  JSON key.
     */
    static JPanel plainName(String name, String key) {
        JLabel keyLabel = new JLabel("(" + key + ")");
        keyLabel.setForeground(KEY_COLOR);
        return row(new JLabel(name), keyLabel);
    }

    /**
     * Keeps saved values readable instead of writing noise such as 0.34999999.
     *
     * @param value Value to round.
     */
    static double rounded(double value) {
        return Math.round(value * PRECISION) / PRECISION;
    }

    /**
     * Enables or disables a control and everything inside it.
     *
     * @param component Control to change.
     * @param enabled   Whether it can be used.
     */
    private static void enableAll(Component component, boolean enabled) {
        component.setEnabled(enabled);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                enableAll(child, enabled);
            }
        }
    }

    /**
     * Adds a named control for each setting, picked by its kind.
     *
     * @param parent Panel to add to.
     * @param fields Settings to show.
     */
    void addFields(JPanel parent, List<SettingField> fields) {
        for (SettingField field : fields) {
            JButton reset = resetButton(field);
            JComponent control = switch (field.kind()) {
                case NUMBER, INTEGER -> numberControl(field, reset);
                case BOOLEAN -> booleanControl(field);
                case CHOICE -> choiceControl(field);
                case TEXT -> textControl(field);
                case VECTOR -> vectorControl(field);
                case PARAM -> null;
                case CURVE -> field.path().equals(CROWN_RADIUS) ? crownRadiusControl(field.path())
                        : curveField(field.path(), text -> document.setJsonText(field.path(), text));
                case WEIGHTS -> blocks.weightsControl(field);
                case BLOCK_RULE -> ruleEditor.control(field.path(), field.key());
                case RANGE -> rangeControl(field);
                case TEXTS -> throw new IllegalArgumentException(field.path() + " belongs on the Information tab");
            };
            if (field.kind() == SettingField.Kind.PARAM) {
                // The name goes above the slider, which is added first so it can take the reset button.
                int at = parent.getComponentCount();
                addParam(parent, field, reset);
                parent.add(nameRow(field, reset), at);
            } else {
                parent.add(nameRow(field, reset));
                control.setAlignmentX(LEFT_ALIGNMENT);
                parent.add(capped(control));
                // The crown settings do nothing until the crown shape style is the envelope.
                if (field.path().startsWith("shapeControl.") && !field.key().equals("style")) {
                    refreshers.add(() -> enableAll(control, document.preset().shapeControl().enabled()));
                }
            }
        }
    }

    /**
     * The button that undoes edits to a setting, back to its last saved value. It is enabled only while the setting
     * differs from the save.
     *
     * @param field The setting.
     */
    private JButton resetButton(SettingField field) {
        JButton reset = small(new JButton("×"));
        reset.setToolTipText("Undo changes to this setting (back to the saved value)");
        reset.addActionListener(event -> structuralLater.accept(() -> document.revertValue(field.path())));
        return reset;
    }

    /**
     * The human name with the JSON key beside it, and the reset button at the end of this row unless the control already
     * placed it beside its number box. An unwritten setting's name is greyed, as it uses its default.
     *
     * @param field The setting.
     * @param reset The setting's reset button.
     */
    private JPanel nameRow(SettingField field, JButton reset) {
        JLabel name = new JLabel(SettingNames.of(field.path()));
        JLabel key = new JLabel("(" + field.key() + ")");
        key.setForeground(KEY_COLOR);
        String tip = SettingNames.tip(field.path());
        if (tip != null) {
            String html = "<html><p width=300>" + tip.replace("&", "&amp;").replace("<", "&lt;") + "</p></html>";
            name.setToolTipText(html);
            key.setToolTipText(html);
        }
        JPanel labels = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        labels.add(name);
        labels.add(key);
        JPanel row = new JPanel(new BorderLayout());
        row.add(labels, BorderLayout.CENTER);
        Color normal = UIManager.getColor("Label.foreground");
        if (reset.getParent() == null) {
            row.add(reset, BorderLayout.EAST);
        }
        refreshers.add(() -> {
            reset.setEnabled(document.changed(field.path()));
            name.setForeground(document.value(field.path()) != null ? normal : KEY_COLOR);
        });
        return capped(row);
    }

    /**
     * A number field with a slider and the reset button beside it. An unlimited value shows a button to set a finite one
     * instead.
     *
     * @param field The setting.
     * @param reset The setting's reset button.
     */
    private JComponent numberControl(SettingField field, JButton reset) {
        JsonNode node = document.value(field.path());
        double value = node != null ? node.asDouble() : field.fallback() instanceof Double number ? number : 0;
        if (Double.isInfinite(value)) {
            JButton set = new JButton("Set");
            set.addActionListener(event -> structuralLater.accept(
                    () -> document.setNumber(field.path(), Math.min(NEW_LIMIT, field.max()))));
            return row(new JLabel("No limit"), set);
        }
        boolean whole = field.kind() == SettingField.Kind.INTEGER;
        SliderScale scale = SliderScale.of(field.path(), field.min(), field.max(), whole);
        JSpinner spinner = spinner(value, field.min(), field.max(), scale, whole,
                number -> {
                    document.setNumber(field.path(), whole ? Math.rint(number) : rounded(number));
                    edited.run();
                });
        return withSlider(spinner, scale, null, null, reset);
    }

    /**
     * A checkbox.
     *
     * @param field The setting.
     */
    private JComponent booleanControl(SettingField field) {
        JsonNode node = document.value(field.path());
        JCheckBox box = new JCheckBox("Enabled", node != null ? node.asBoolean() : Boolean.TRUE.equals(field.fallback()));
        box.setName(field.path());
        if (field.path().equals(RELATIVE_RADIUS)) {
            // The curve is rewritten in the new unit so the crown keeps its size, and the panel rebuilt to show it.
            box.addActionListener(event -> {
                boolean relative = box.isSelected();
                structuralLater.accept(() -> {
                    convertCrownRadius(relative);
                    document.setBoolean(field.path(), relative);
                });
            });
            return box;
        }
        box.addActionListener(event -> {
            document.setBoolean(field.path(), box.isSelected());
            edited.run();
        });
        return box;
    }

    /**
     * Rewrites the crown radius curve between blocks and shares of the tree's height, using the current tree: a radius
     * in blocks is multiplied by the size scale, and a relative one by the tree's height, so dividing by height over size
     * scale keeps the crown the same. Left alone when no tree has been measured yet.
     *
     * @param toRelative Whether the curve becomes relative.
     */
    private void convertCrownRadius(boolean toRelative) {
        double blocksPerShare = treeSize.getAsDouble();
        if (!(blocksPerShare > 0) || document.preset().shapeControl().relativeRadius() == toRelative) {
            return;
        }
        double[][] points = document.preset().shapeControl().radius().points();
        double steps = toRelative ? 100 : 10;
        for (double[] point : points) {
            double value = toRelative ? point[1] / blocksPerShare : point[1] * blocksPerShare;
            point[1] = Math.round(value * steps) / steps;
        }
        document.setJsonText(CROWN_RADIUS, CrownProfileEditor.json(points));
    }

    /**
     * A drop-down of the allowed values; branch level lists show the preset's current levels.
     *
     * @param field The setting.
     */
    private JComponent choiceControl(SettingField field) {
        JsonNode node = document.value(field.path());
        String current = node != null ? node.asString() : String.valueOf(field.fallback());
        List<String> options = field.options();
        if (field.key().equals("nearBranch")) {
            options = new ArrayList<>(List.of("any"));
            document.preset().levels().stream().map(LevelPreset::name).forEach(options::add);
        }
        JComboBox<String> combo = new JComboBox<>(options.toArray(String[]::new));
        // Blank while nothing is picked and there is no default.
        combo.setSelectedIndex(current.isEmpty() ? -1 : Math.max(0, options.indexOf(current)));
        if (field.path().startsWith("conquest.")) {
            ListCellRenderer<? super String> plain = combo.getRenderer();
            combo.setRenderer((list, value, index, selected, focused) -> plain.getListCellRendererComponent(list,
                    value == null ? null : Character.toUpperCase(value.charAt(0)) + value.substring(1).replace('_', ' '),
                    index, selected, focused));
        }
        // A different type or mode can change which settings exist.
        combo.addActionListener(event -> {
            String picked = (String) combo.getSelectedItem();
            if (!picked.equals(current)) {
                structuralLater.accept(() -> document.setText(field.path(), picked));
            }
        });
        return combo;
    }

    /**
     * A text field; clearing it puts back the saved text.
     *
     * @param field The setting.
     */
    private JComponent textControl(SettingField field) {
        JsonNode node = document.value(field.path());
        String current = node != null ? node.asString() : String.valueOf(field.fallback());
        JTextField text = new JTextField(current);
        onCommit(document, text, typed -> {
            String trimmed = typed.trim();
            String saved = document.value(field.path()) != null ? document.value(field.path()).asString() : current;
            if (trimmed.isEmpty()) {
                text.setText(saved);
            } else if (!trimmed.equals(saved)) {
                structuralLater.accept(() -> document.setText(field.path(), trimmed));
            }
        });
        return text;
    }

    /**
     * Three number fields for x, y and z.
     *
     * @param field The setting.
     */
    private JComponent vectorControl(SettingField field) {
        JsonNode node = document.value(field.path());
        Vector3d fallback = field.fallback() instanceof Vector3d vector ? vector : Vector3d.ZERO;
        double[] shown = node != null
                ? new double[]{node.get(0).asDouble(), node.get(1).asDouble(), node.get(2).asDouble()}
                : new double[]{fallback.x(), fallback.y(), fallback.z()};
        JSpinner[] parts = new JSpinner[3];
        DoubleConsumer write = ignored -> {
            document.setVector(field.path(), rounded(number(parts[0])), rounded(number(parts[1])), rounded(number(parts[2])));
            edited.run();
        };
        double step = field.key().equals("position") ? 1 : field.key().equals("groundNormal") ? 0.05 : 0.1;
        SliderScale scale = new SliderScale(-1, 1, step, false);
        JPanel row = new JPanel(new GridLayout(1, 3, 4, 0));
        for (int i = 0; i < 3; i++) {
            parts[i] = spinner(shown[i], Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, scale, false, write);
            row.add(parts[i]);
        }
        return row;
    }

    /**
     * A base value, with a dice button for its variance and a chart button for its profile, each opening a pane
     * underneath.
     *
     * @param parent Panel to add to.
     * @param field  The setting.
     * @param reset  Reset button to put beside the number box, or null.
     */
    private void addParam(JPanel parent, SettingField field, JButton reset) {
        String path = field.path();
        double fallback = field.fallback() instanceof Double number ? number : 0;
        SliderScale scale = SliderScale.of(path, field.min(), field.max(), false);
        JSpinner base = spinner(document.paramPart(path, "base", fallback), Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY, scale, false, value -> {
                    document.setParamPart(path, "base", rounded(value));
                    edited.run();
                });
        boolean ownBranch = path.matches(ALONG_OWN_BRANCH);
        Pane random = pane(parent, path + "/random", "dice", "Randomness: how much this varies per tree and per branch",
                () -> document.paramPart(path, "treeVariance", 0) != 0 || document.paramPart(path, "branchVariance", 0) != 0,
                body -> {
                    addVariance(body, path, "treeVariance", "Variance per tree", scale.forVariance());
                    addVariance(body, path, "branchVariance", "Variance per branch", scale.forVariance());
                });
        Pane profile = pane(parent, path + "/profile", "chart", ownBranch
                        ? "Profile: how this changes from the branch's base to its tip"
                        : "Profile: how this changes with where the branch grows on its parent",
                () -> document.value(path) != null && document.value(path).has("profile"),
                body -> addProfile(body, path, fallback, ownBranch));
        parent.add(capped(withSlider(base, scale, random.button(), profile.button(), reset)));
        parent.add(random.body());
        parent.add(profile.body());
    }

    /**
     * The profile's name, a one-line hint and its curve, with a fuller explanation on hover.
     *
     * @param body      Panel to add to.
     * @param path      Path of the variable setting.
     * @param fallback  Base value when the setting is not written.
     * @param ownBranch Whether the profile runs along the branch itself rather than its parent.
     */
    private void addProfile(JPanel body, String path, double fallback, boolean ownBranch) {
        body.add(plainName(ownBranch ? "Scale along this branch" : "Scale by spot on the parent", "profile"));
        String explained = (ownBranch
                ? "Multiplies the value from this branch's base (0) to its tip (1)."
                : "Multiplies the value by where the branch grows on its parent: 0 at the parent's base, 1 at its tip.")
                + " For example [[0, 1], [1, 0.5]] halves it toward the tip. Empty: no change.";
        JLabel hint = new JLabel(ownBranch ? "0 = branch base, 1 = branch tip; empty = none"
                : "0 = parent base, 1 = parent tip; empty = none");
        hint.setForeground(KEY_COLOR);
        hint.setToolTipText(explained);
        hint.setAlignmentX(LEFT_ALIGNMENT);
        body.add(hint);
        JTextField curve = curveField(path + ".profile", text -> document.setParamProfile(path, fallback, text));
        curve.setToolTipText(explained);
        // A shape button writes its curve at the slider's strength; moving the slider reshapes the last one picked.
        JSlider strength = new JSlider(0, 100, 50);
        strength.setName("strength");
        strength.setToolTipText("How far the shape dips below ×1");
        ProfileShape[] picked = {null};
        Runnable write = () -> {
            double[][] points = picked[0].points().apply(strength.getValue() / 100.0);
            String json = points == null ? "" : CrownProfileEditor.json(points);
            curve.setText(json);
            document.setParamProfile(path, fallback, json);
            edited.run();
        };
        JPanel shapes = row();
        for (ProfileShape shape : PROFILE_SHAPES) {
            JButton button = small(new JButton(new FlatSVGIcon(
                    "icons/profile-" + shape.name().toLowerCase(Locale.ROOT) + ".svg", ICON_SIZE, ICON_SIZE)));
            button.setName(shape.name());
            button.setToolTipText(shape.name() + ": " + shape.tip());
            button.addActionListener(event -> {
                picked[0] = shape;
                write.run();
            });
            shapes.add(button);
        }
        strength.addChangeListener(event -> {
            if (picked[0] != null) {
                write.run();
            }
        });
        body.add(shapes);
        body.add(capped(row(new JLabel("Strength"), strength)));
        body.add(capped(curve));
    }

    /**
     * An icon toggle that opens a pane of extra controls under a setting. The icon carries a dot while what the pane
     * edits is set, and the pane remembers being open across redraws.
     *
     * @param parent Panel the pane goes in, redrawn when it opens or closes.
     * @param id     Remembers whether the pane is open; also the toggle's name.
     * @param icon   Icon file name.
     * @param tip    Tooltip.
     * @param set    Whether what the pane edits is set.
     * @param fill   Builds the pane's rows.
     */
    private Pane pane(JPanel parent, String id, String icon, String tip, BooleanSupplier set, Consumer<JPanel> fill) {
        FlatSVGIcon picture = new FlatSVGIcon("icons/" + icon + ".svg", ICON_SIZE, ICON_SIZE);
        JToggleButton button = small(new JToggleButton(picture));
        button.setName(id);
        button.setToolTipText(tip);
        button.setSelected(expanded.contains(id));
        // A set value turns the icon the accent color.
        Runnable mark = () -> {
            picture.setColorFilter(set.getAsBoolean() ? new FlatSVGIcon.ColorFilter(color -> UiParts.ACCENT) : null);
            button.repaint();
        };
        mark.run();
        refreshers.add(mark);
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(LEFT_ALIGNMENT);
        body.setBorder(UiParts.BRACKET);
        if (button.isSelected()) {
            fill.accept(body);
        }
        body.setVisible(button.isSelected());
        button.addActionListener(event -> {
            if (button.isSelected()) {
                expanded.add(id);
                if (body.getComponentCount() == 0) {
                    fill.accept(body);
                }
            } else {
                expanded.remove(id);
            }
            body.setVisible(button.isSelected());
            parent.revalidate();
            parent.repaint();
        });
        return new Pane(button, body);
    }

    /**
     * A labeled number field and slider for one variance of a variable setting.
     *
     * @param body  Panel to add to.
     * @param path  Path of the variable setting.
     * @param part  {@code treeVariance} or {@code branchVariance}.
     * @param label Label shown.
     * @param scale Maps slider positions to values.
     */
    private void addVariance(JPanel body, String path, String part, String label, SliderScale scale) {
        body.add(plainName(label, part));
        JSpinner spinner = spinner(document.paramPart(path, part, 0), 0, Double.POSITIVE_INFINITY, scale, false, value -> {
            document.setParamPart(path, part, rounded(value));
            edited.run();
        });
        body.add(capped(withSlider(spinner, scale, null, null, null)));
    }

    /**
     * The crown radius curve as text with the crown's side view below it. Either one updates the other.
     *
     * @param path Path of the radius curve.
     */
    private JComponent crownRadiusControl(String path) {
        JTextField text = curveField(path, typed -> document.setJsonText(path, typed));
        CrownProfileEditor editor = new CrownProfileEditor(document.preset().shapeControl().radius().points(), json -> {
            text.setText(json);
            document.setJsonText(path, json);
            edited.run();
        });
        editor.setRelative(document.preset().shapeControl().relativeRadius());
        refreshers.add(() -> {
            editor.setRelative(document.preset().shapeControl().relativeRadius());
            editor.setPoints(document.preset().shapeControl().radius().points());
        });
        editor.onPreview(points -> profileShown.accept(points));
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        text.setAlignmentX(LEFT_ALIGNMENT);
        editor.setAlignmentX(LEFT_ALIGNMENT);
        panel.add(text);
        panel.add(Box.createVerticalStrut(4));
        panel.add(editor);
        return panel;
    }

    /**
     * Curves are typed as [[t, value], ...] and apply on Enter or when focus leaves the field.
     *
     * @param path  Path of the curve setting.
     * @param apply Receives the typed text.
     */
    private JTextField curveField(String path, Consumer<String> apply) {
        JsonNode node = document.value(path);
        JTextField text = new JTextField(node == null ? "" : node.toString());
        text.setToolTipText("[[t, value], ...] then Enter; blank for the default");
        text.setAlignmentX(LEFT_ALIGNMENT);
        String[] applied = {text.getText()};
        onCommit(document, text, typed -> {
            if (!typed.equals(applied[0])) {
                applied[0] = typed;
                apply.accept(typed);
                edited.run();
            }
        });
        return text;
    }

    /**
     * Two number fields for a minimum and maximum; a minimum above the maximum is not stored.
     *
     * @param field The setting.
     */
    private JComponent rangeControl(SettingField field) {
        JsonNode node = document.value(field.path());
        double low = field.min();
        double high = field.max();
        if (node != null && node.isArray() && node.size() == 2) {
            low = node.get(0).asDouble();
            high = node.get(1).asDouble();
        } else if (field.fallback() instanceof List<?> pair && pair.size() == 2) {
            low = ((Number) pair.get(0)).doubleValue();
            high = ((Number) pair.get(1)).doubleValue();
        }
        JSpinner[] parts = new JSpinner[2];
        DoubleConsumer write = ignored -> {
            double min = rounded(number(parts[0]));
            double max = rounded(number(parts[1]));
            if (min <= max) {
                document.setRange(field.path(), min, max);
                edited.run();
            }
        };
        SliderScale scale = new SliderScale(field.min(), field.max(), 0.05, false);
        parts[0] = spinner(low, field.min(), field.max(), scale, false, write);
        parts[1] = spinner(high, field.min(), field.max(), scale, false, write);
        JPanel row = new JPanel(new GridLayout(1, 2, 4, 0));
        row.add(parts[0]);
        row.add(parts[1]);
        return row;
    }

    /**
     * A ready-made profile.
     *
     * @param name   Name in the tooltip; its icon is {@code icons/profile-<name>.svg}.
     * @param tip    What it does.
     * @param points Its curve for a strength from 0 to 1, or null to remove the profile.
     */
    private record ProfileShape(String name, String tip, DoubleFunction<double[][]> points) {
    }

    /**
     * An icon toggle and the pane it opens under a setting.
     *
     * @param button The toggle.
     * @param body   The pane, built the first time it opens.
     */
    private record Pane(JToggleButton button, JPanel body) {
    }
}
