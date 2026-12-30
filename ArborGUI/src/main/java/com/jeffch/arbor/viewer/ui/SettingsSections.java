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

import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.viewer.render.DensityRenderer;
import tools.jackson.databind.JsonNode;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

import static com.jeffch.arbor.viewer.ui.FieldControls.plainName;
import static com.jeffch.arbor.viewer.ui.SettingsPanel.*;
import static com.jeffch.arbor.viewer.ui.UiParts.*;
import static java.awt.Component.LEFT_ALIGNMENT;

/**
 * The settings editor's fold-out sections and the list controls around them: adding, removing, renaming and moving
 * levels, forces, leaves, plant layers and decorators, dragging leaves onto a level, and telling the viewer which
 * levels and leaves are open. Runs on the Swing thread.
 */
final class SettingsSections {
    private static final int DRAG_START_PIXELS = 5;
    private static final int LEAF_INDENT = 22;
    /**
     * Each decorator's title and its key under {@code decorators}, in display order.
     */
    private static final Map<String, String> DECORATORS = new LinkedHashMap<>();

    static {
        DECORATORS.put("Pinecones", "pinecones");
        DECORATORS.put("Vines", "vines");
        DECORATORS.put("Moss", "moss");
        DECORATORS.put("Fungus", "fungus");
        DECORATORS.put("Lichen", "lichen");
    }

    private final PresetDocument document;
    private final FieldControls fields;
    private final BlockRuleEditor ruleEditor;
    private final SettingsPanel.Body treeBody;
    private final SettingsPanel.Body decoratorBody;
    private final Set<String> expanded;
    private final List<LevelRow> levelRows = new ArrayList<>();
    private final List<Integer> leafRows = new ArrayList<>();
    private final List<Fold> layerRows = new ArrayList<>();
    private final IntConsumer leavesShown;
    private final IntConsumer levelShown;
    private final Runnable refresh;
    private final Consumer<Runnable> structuralLater;

    /**
     * @param document        Preset being edited.
     * @param fields          Makes each setting's row.
     * @param ruleEditor      Makes the add-block-type menu.
     * @param treeBody        The Tree tab, whose levels and leaves are tracked and where leaves are dragged.
     * @param decoratorBody   The Decorators tab, whose sections can be removed.
     * @param expanded        Ids of the open sections and panes, kept across redraws.
     * @param leavesShown     Told which leaf generators are being edited, one bit each.
     * @param levelShown      Told which branch level to outline, or -1 for none.
     * @param refresh         Brings the rows and status up to date.
     * @param structuralLater Runs an edit that changes which rows exist, after the current event.
     */
    SettingsSections(PresetDocument document, FieldControls fields, BlockRuleEditor ruleEditor,
                     SettingsPanel.Body treeBody, SettingsPanel.Body decoratorBody, Set<String> expanded,
                     IntConsumer leavesShown, IntConsumer levelShown, Runnable refresh,
                     Consumer<Runnable> structuralLater) {
        this.document = document;
        this.fields = fields;
        this.ruleEditor = ruleEditor;
        this.treeBody = treeBody;
        this.decoratorBody = decoratorBody;
        this.expanded = expanded;
        this.leavesShown = leavesShown;
        this.levelShown = levelShown;
        this.refresh = refresh;
        this.structuralLater = structuralLater;
    }

    /**
     * The position in the list of a plant layer or force section, or -1 for any other section.
     *
     * @param section     Section to look up.
     * @param titlePrefix Start of the titles of that kind of section.
     */
    private static int listIndex(PresetDocument.Section section, String titlePrefix) {
        if (!section.title().startsWith(titlePrefix) || section.groups().isEmpty()
                || section.groups().get(0).fields().isEmpty()) {
            return -1;
        }
        String path = section.groups().get(0).fields().get(0).path();
        return Integer.parseInt(path.substring(path.indexOf('[') + 1, path.indexOf(']')));
    }

    /**
     * Forgets the tracked levels and leaves before the tabs are rebuilt.
     */
    void clearRows() {
        levelRows.clear();
        leafRows.clear();
        layerRows.clear();
    }

    /**
     * One button whose menu lists the decorators the preset does not have yet, with a hint while there are none.
     */
    JPanel addDecoratorRow() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setAlignmentX(LEFT_ALIGNMENT);
        JPopupMenu menu = new JPopupMenu();
        DECORATORS.forEach((title, key) -> {
            if (!document.hasDecorator(key)) {
                JMenuItem item = new JMenuItem(title);
                item.addActionListener(event -> structuralLater.accept(() -> {
                    expanded.add(title);
                    document.addDecorator(key);
                }));
                menu.add(item);
            }
        });
        if (document.decoratorSections().isEmpty()) {
            JLabel hint = new JLabel("No decorators yet.");
            hint.setToolTipText("Pinecones, vines, moss, fungus and lichen added to the finished tree");
            hint.setForeground(KEY_COLOR);
            panel.add(row(hint));
        }
        if (menu.getComponentCount() > 0) {
            JButton add = new JButton("Add decorator");
            add.setComponentPopupMenu(menu);
            add.addActionListener(event -> menu.show(add, 0, add.getHeight()));
            panel.add(row(add));
        }
        return panel;
    }

    /**
     * The level count with buttons to add or remove a level and to add a force.
     *
     * @param parent Panel to add to.
     */
    void addLevelControls(JPanel parent) {
        JButton remove = new JButton("-");
        JButton add = new JButton("+");
        JButton force = new JButton("Add force");
        remove.setToolTipText("Remove the finest level");
        add.setToolTipText("Add a finer level");
        remove.setEnabled(document.levelCount() > 1);
        remove.addActionListener(event -> structuralLater.accept(document::removeLevel));
        add.addActionListener(event -> structuralLater.accept(document::addLevel));
        JPopupMenu kinds = new JPopupMenu();
        for (String kind : PresetDocument.FORCE_KINDS) {
            JMenuItem item = new JMenuItem(Character.toUpperCase(kind.charAt(0)) + kind.substring(1));
            item.addActionListener(event -> structuralLater.accept(() -> document.addForce(kind)));
            kinds.add(item);
        }
        force.addActionListener(event -> kinds.show(force, 0, force.getHeight()));
        parent.add(row(new JLabel("Branch levels: " + document.levelCount()), remove, add, force));
    }

    /**
     * Lets a leaf section be dragged so that it belongs to the level it is dropped below.
     *
     * @param header Section header to drag.
     * @param leaf   Position of the leaf generator.
     */
    private void makeDraggable(JToggleButton header, int leaf) {
        header.setToolTipText("Drag below a level to grow these leaves on it");
        MouseAdapter drag = new MouseAdapter() {
            private Point start;
            private boolean dragging;
            private LevelRow target;

            @Override
            public void mousePressed(MouseEvent event) {
                start = event.getPoint();
                dragging = false;
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (start == null || !dragging && start.distance(event.getPoint()) < DRAG_START_PIXELS) {
                    return;
                }
                if (!dragging) {
                    dragging = true;
                    // Disarming stops the release from also opening or closing the section.
                    header.getModel().setArmed(false);
                    header.getModel().setPressed(false);
                    header.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
                Point point = SwingUtilities.convertPoint(header, event.getPoint(), treeBody);
                treeBody.scrollRectToVisible(new Rectangle(point.x, point.y - 24, 1, 48));
                target = levelAt(point.y);
                treeBody.showDropLine(target == null ? -1 : target.bottom());
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (!dragging) {
                    return;
                }
                dragging = false;
                header.setCursor(Cursor.getDefaultCursor());
                treeBody.showDropLine(-1);
                String path = "leaves[" + leaf + "].parent";
                if (target != null && !target.name().equals(document.value(path).asString())) {
                    String level = target.name();
                    structuralLater.accept(() -> document.setText(path, level));
                }
            }
        };
        header.addMouseListener(drag);
        header.addMouseMotionListener(drag);
    }

/**
 * Lets a plant layer's section be dragged above or below the others to reorder them.
 *
 * @param header Section header to drag.
 * @param layer  Position of the layer.
 * @param parent Panel holding the layer sections.
 */
private void makeLayerDraggable(JToggleButton header, int layer, SettingsPanel.Body parent) {
    header.setToolTipText("Drag to reorder");
    MouseAdapter drag = new MouseAdapter() {
        private Point start;
        private boolean dragging;
        private int slot;

        @Override
        public void mousePressed(MouseEvent event) {
            start = event.getPoint();
            dragging = false;
        }

        @Override
        public void mouseDragged(MouseEvent event) {
            if (start == null || !dragging && start.distance(event.getPoint()) < DRAG_START_PIXELS) {
                return;
            }
            if (!dragging) {
                dragging = true;
                // Disarming stops the release from also opening or closing the section.
                header.getModel().setArmed(false);
                header.getModel().setPressed(false);
                header.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }
            Point point = SwingUtilities.convertPoint(header, event.getPoint(), parent);
            parent.scrollRectToVisible(new Rectangle(point.x, point.y - 24, 1, 48));
            // The slot is how many layer headers the pointer has passed the middle of.
            slot = 0;
            int line = 0;
            for (Fold fold : layerRows) {
                Rectangle at = boundsIn(fold.header(), parent);
                if (point.y > at.y + at.height / 2) {
                    slot++;
                }
            }
            if (slot < layerRows.size()) {
                line = boundsIn(layerRows.get(slot).header(), parent).y;
            } else {
                Fold last = layerRows.getLast();
                Rectangle end = boundsIn(last.body().isVisible() ? last.body() : last.header(), parent);
                line = end.y + end.height;
            }
            parent.showDropLine(line);
        }

        @Override
        public void mouseReleased(MouseEvent event) {
            if (!dragging) {
                return;
            }
            dragging = false;
            header.setCursor(Cursor.getDefaultCursor());
            parent.showDropLine(-1);
            // Taking the layer out first shifts every later slot up by one.
            int move = (slot > layer ? slot - 1 : slot) - layer;
            if (move != 0) {
                structuralLater.accept(() -> document.moveLayer(layer, move));
            }
        }
    };
    header.addMouseListener(drag);
    header.addMouseMotionListener(drag);
}

private static Rectangle boundsIn(Component component, Component ancestor) {
    return SwingUtilities.convertRectangle(component.getParent(), component.getBounds(), ancestor);
}

/**
 * The level whose section contains this height in the tree tab, or null above the first level.
     *
     * @param y Height in the tree tab's coordinates.
     */
    private LevelRow levelAt(int y) {
        LevelRow found = null;
        for (LevelRow row : levelRows) {
            if (row.fold().header().getY() <= y) {
                found = row;
            }
        }
        return found;
    }

    /**
     * Adds a fold-out section for each part of the preset, with the extra buttons some need: layer controls, rename
     * fields, remove buttons and the add-block-type menu. Sections keep their open state across rebuilds, even after a
     * rename.
     *
     * @param parent   Panel to add to.
     * @param sections Sections to show.
     */
    void addSections(JPanel parent, List<PresetDocument.Section> sections) {
        for (PresetDocument.Section section : sections) {
            int layer = listIndex(section, "Plant layer: ");
            int force = listIndex(section, "Force: ");
            int leaf = listIndex(section, "Leaves ");
            int level = listIndex(section, "Level: ");
            // A renamed layer, force or level, or moved leaves, keep their identity, so the section stays open.
            String id = layer >= 0 ? "plant-layer-" + layer : force >= 0 ? "force-" + force
                    : leaf >= 0 ? "leaves-" + leaf : level >= 0 ? "level-" + level : section.title();
            String title = leaf >= 0 ? "≡ " + section.title() : section.title();
            parent.add(UiParts.separator());
            Fold fold = addFold(parent, id, title, leaf >= 0 ? 1 : 0, body -> {
                if (layer >= 0) {
                    body.add(layerButtons(layer));
                }
                if (level >= 0) {
                    addRename(body, "levels[" + level + "].name", typed -> document.renameLevel(level, typed));
                }
                if (force >= 0) {
                    addRename(body, "forces[" + force + "].name", typed -> document.renameForce(force, typed));
                    JButton remove = new JButton("Remove force");
                    remove.addActionListener(event -> structuralLater.accept(() -> document.removeForce(force)));
                    body.add(row(remove));
                }
                for (PresetDocument.Group group : section.groups()) {
                    if (group.title().isEmpty()) {
                        fields.addFields(body, group.fields());
                    } else {
                        addFold(body, id + "/" + group.title(), SettingNames.group(group.title()), 1,
                                inner -> fields.addFields(inner, group.fields()));
                    }
                }
                if (section.title().equals("Blocks")) {
                    body.add(addBlockTypeButton());
                }
            });
            if (parent == decoratorBody) {
                String key = DECORATORS.get(section.title());
                addClose(fold, "Remove this decorator", () -> document.removeDecorator(key));
            }
            if (layer >= 0) {
                addClose(fold, "Remove this plant layer", () -> document.removeLayer(layer));
                layerRows.add(fold);
                makeLayerDraggable(fold.header(), layer, (SettingsPanel.Body) parent);
            }
            if (force >= 0) {
                addClose(fold, "Remove this force", () -> document.removeForce(force));
            }
            if (leaf >= 0) {
                addClose(fold, "Remove these leaves", () -> document.removeLeaves(leaf));
            }
            // Only the finest level can go: finer levels and leaves grow on the ones above.
            if (level > 0 && level == document.levelCount() - 1 && parent == treeBody) {
                addClose(fold, "Remove this level", document::removeLevel);
            }
            if (leaf >= 0) {
                Insets margin = fold.header().getMargin();
                fold.header().setMargin(new Insets(margin.top, LEAF_INDENT, margin.bottom, margin.right));
                makeDraggable(fold.header(), leaf);
            }
            if (leaf >= 0 && parent == treeBody) {
                leafRows.add(leaf);
                fold.header().addActionListener(event -> SwingUtilities.invokeLater(this::reportLevel));
            }
            if (level >= 0 && parent == treeBody) {
                levelRows.add(new LevelRow(document.value("levels[" + level + "].name").asString(), fold));
                // Swing runs the last listener added first, so wait for the fold's own listener to update the open set.
                fold.header().addActionListener(event -> SwingUtilities.invokeLater(this::reportLevel));
            }
        }
        if (!sections.isEmpty()) {
            parent.add(UiParts.separator());
        }
    }

    /**
     * Puts a small × at the right end of a section header that removes the section.
     *
     * @param fold   Section to give the button.
     * @param tip    Tooltip saying what goes.
     * @param remove Removes it from the preset.
     */
    private void addClose(Fold fold, String tip, Runnable remove) {
        JButton close = small(new JButton("×"));
        close.putClientProperty("JButton.buttonType", "borderless");
        close.setToolTipText(tip);
        close.addActionListener(event -> structuralLater.accept(remove));
        fold.header().setLayout(new BorderLayout());
        fold.header().add(close, BorderLayout.EAST);
    }

    /**
     * A button whose menu lists the block types that can still be added.
     */
    private JPanel addBlockTypeButton() {
        JPopupMenu menu = ruleEditor.addMenu(document.preset().shapes().survival());
        JButton add = new JButton("Add block type");
        add.setEnabled(menu.getComponentCount() > 0);
        add.addActionListener(event -> menu.show(add, 0, add.getHeight()));
        return row(add);
    }

    /**
     * A name box that applies on Enter or leaving the field. A refused name is flagged and changes nothing.
     *
     * @param body   Panel to add to.
     * @param path   Path of the name setting.
     * @param rename Applies a typed name, returning an error message or null.
     */
    private void addRename(JPanel body, String path, Function<String, String> rename) {
        JsonNode node = document.value(path);
        String current = node == null ? "" : node.asString();
        JTextField text = new JTextField(current);
        text.setAlignmentX(LEFT_ALIGNMENT);
        JLabel refused = new JLabel();
        refused.setForeground(ERROR_COLOR);
        refused.setAlignmentX(LEFT_ALIGNMENT);
        refused.setVisible(false);
        onCommit(document, text, typed -> {
            String problem = typed.trim().equals(current) ? null : rename.apply(typed);
            text.putClientProperty("JComponent.outline", problem == null ? null : "error");
            refused.setText(problem);
            refused.setVisible(problem != null);
            body.revalidate();
            if (problem == null && !typed.trim().equals(current)) {
                structuralLater.accept(() -> {
                });
            }
        });
        body.add(plainName("Name", "name"));
        body.add(capped(text));
        body.add(refused);
    }

    /**
     * Duplicate and remove buttons for one plant layer.
     *
     * @param index Position of the layer.
     */
    private JPanel layerButtons(int index) {
        JButton duplicate = new JButton("Duplicate");
        JButton remove = new JButton("Remove");
        duplicate.addActionListener(event -> structuralLater.accept(() -> document.duplicateLayer(index)));
        remove.addActionListener(event -> structuralLater.accept(() -> document.removeLayer(index)));
        return row(duplicate, remove);
    }

    /**
     * A titled section whose rows are only built while it is open, so large presets stay responsive.
     *
     * @param parent Panel to add to.
     * @param id     Remembers whether the section is open across redraws.
     * @param title  Header text.
     * @param depth  Nesting depth, which sets the indent.
     * @param fill   Builds the rows when the section opens.
     */
    private Fold addFold(JPanel parent, String id, String title, int depth, Consumer<JPanel> fill) {
        boolean open = expanded.contains(id);
        JToggleButton header = new JToggleButton((open ? "▾ " : "▸ ") + title, open);
        header.putClientProperty("JButton.buttonType", "borderless");
        header.setHorizontalAlignment(JToggleButton.LEFT);
        // FlatLaf ignores setFocusPainted on toggle buttons, so the header takes no focus at all.
        header.setFocusable(false);
        header.setAlignmentX(LEFT_ALIGNMENT);
        header.setMaximumSize(new Dimension(Integer.MAX_VALUE, header.getPreferredSize().height));
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(LEFT_ALIGNMENT);
        body.setBorder(BorderFactory.createEmptyBorder(2, 10 + depth * 4, 6, 0));
        body.setVisible(open);
        if (open) {
            fill.accept(body);
        }
        header.addActionListener(event -> {
            boolean nowOpen = header.isSelected();
            header.setText((nowOpen ? "▾ " : "▸ ") + title);
            if (nowOpen) {
                expanded.add(id);
                if (body.getComponentCount() == 0) {
                    fill.accept(body);
                    refresh.run();
                }
            } else {
                expanded.remove(id);
            }
            body.setVisible(nowOpen);
            parent.revalidate();
            parent.repaint();
        });
        parent.add(header);
        parent.add(body);
        return new Fold(header, body);
    }

    /**
     * Tells the viewer the first branch level to outline, or -1 for none: the first level whose section is open, or
     * whose leaves section is open. Also tells it which leaf generators to bring out: those with an open section, and
     * those growing on a level with an open section.
     */
    void reportLevel() {
        int open = -1;
        int mask = 0;
        for (int i = levelRows.size() - 1; i >= 0; i--) {
            boolean leavesOpen = false;
            for (int leaf : leafRows) {
                leavesOpen |= expanded.contains("leaves-" + leaf)
                        && levelRows.get(i).name().equals(document.value("leaves[" + leaf + "].parent").asString());
            }
            if (expanded.contains("level-" + i) || leavesOpen) {
                open = i;
            }
        }
        for (int leaf : leafRows) {
            String parent = document.value("leaves[" + leaf + "].parent").asString();
            boolean levelOpen = false;
            for (int i = 0; i < levelRows.size(); i++) {
                levelOpen |= expanded.contains("level-" + i) && levelRows.get(i).name().equals(parent);
            }
            if ((expanded.contains("leaves-" + leaf) || levelOpen) && leaf < DensityRenderer.MAX_OWNERS) {
                mask |= 1 << leaf;
            }
        }
        leavesShown.accept(mask);
        levelShown.accept(open);
    }

    /**
     * A section's parts.
     *
     * @param header Button that opens and closes the section.
     * @param body   Panel holding the section's rows.
     */
    private record Fold(JToggleButton header, JPanel body) {
    }

    /**
     * A branch level that leaves can be dropped below.
     *
     * @param name The level's name.
     * @param fold The level's section.
     */
    private record LevelRow(String name, Fold fold) {
        /**
         * Where dropped leaves will appear, just under the level's own settings.
         */
        int bottom() {
            JComponent last = fold.body().isVisible() ? fold.body() : fold.header();
            return last.getY() + last.getHeight();
        }
    }
}
