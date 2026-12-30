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

import com.jeffch.arbor.preset.BlockRole;
import com.jeffch.arbor.preset.PresetDocument;
import com.jeffch.arbor.preset.SettingField;
import com.jeffch.arbor.shape.TreeBlocks;
import com.jeffch.arbor.viewer.minecraft.BlockCatalog;
import com.jeffch.arbor.viewer.minecraft.BlockModels;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.jeffch.arbor.viewer.ui.FieldControls.rounded;
import static com.jeffch.arbor.viewer.ui.SettingsPanel.*;
import static com.jeffch.arbor.viewer.ui.UiParts.capped;
import static com.jeffch.arbor.viewer.ui.UiParts.row;
import static java.awt.Component.LEFT_ALIGNMENT;

/**
 * The settings editor's block choosers: a button opening a searchable list of suitable blocks, and the weighted block
 * lists built from them. Runs on the Swing thread.
 */
final class BlockPickers {
    private final PresetDocument document;
    private final Supplier<BlockCatalog> catalog;
    private final Runnable edited;
    private final Consumer<Runnable> structuralLater;

    /**
     * @param document        Preset being edited.
     * @param catalog         Blocks the pickers offer, or null without assets; asked each time it is needed.
     * @param edited          Told after an edit that keeps the same rows.
     * @param structuralLater Runs an edit that changes which rows exist, after the current event.
     */
    BlockPickers(PresetDocument document, Supplier<BlockCatalog> catalog, Runnable edited,
                 Consumer<Runnable> structuralLater) {
        this.document = document;
        this.catalog = catalog;
        this.edited = edited;
        this.structuralLater = structuralLater;
    }

    /**
     * A weighted block list: one row per block with its picker, weight and remove button.
     *
     * @param field The setting.
     */
    JComponent weightsControl(SettingField field) {
        String path = field.path();
        boolean plant = path.startsWith("plantLayers[") || path.startsWith("decorators.vines.");
        boolean decorator = path.startsWith("decorators.");
        boolean growth = path.startsWith("decorators.fungus.") || path.startsWith("decorators.lichen.");
        String role = plant ? "plant" : growth ? "growth" : path.startsWith("decorators.pinecones.") ? "button"
                : decorator ? "solid" : field.key();
        boolean allowOff = !plant && !decorator && !role.equals("log") && !path.startsWith("survival.");
        LinkedHashMap<String, Double> weights = document.weights(path);
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        if (weights.isEmpty() && field.fallback() instanceof String note) {
            JLabel label = new JLabel(note);
            label.setForeground(KEY_COLOR);
            list.add(label);
        }
        weights.forEach((block, weight) -> {
            JComponent picker = blockPicker(role, allowOff, block,
                    chosen -> structuralLater.accept(() -> document.renameBlock(path, block, chosen)));
            JSpinner amount = spinner(weight, 0, 1000, new SliderScale(0, 1000, 0.5, false), false, value -> {
                document.setWeight(path, block, rounded(value));
                edited.run();
            });
            amount.setPreferredSize(new Dimension(80, amount.getPreferredSize().height));
            JButton remove = new JButton("×");
            remove.setMargin(new java.awt.Insets(0, 4, 0, 4));
            remove.setToolTipText("Remove this block");
            remove.addActionListener(event -> structuralLater.accept(() -> document.removeBlock(path, block)));
            JPanel right = new JPanel(new BorderLayout(2, 0));
            right.add(amount, BorderLayout.CENTER);
            right.add(remove, BorderLayout.EAST);
            JPanel row = new JPanel(new BorderLayout(4, 0));
            row.add(picker, BorderLayout.CENTER);
            row.add(right, BorderLayout.EAST);
            row.setAlignmentX(LEFT_ALIGNMENT);
            list.add(capped(row));
        });
        JButton add = new JButton("Add block");
        add.addActionListener(event -> {
            String added = newBlock(path, role, weights.keySet());
            structuralLater.accept(() -> document.addBlock(path, added));
        });
        list.add(row(add));
        return list;
    }

    /**
     * A button that opens a searchable block list. Without assets the block is a text field.
     *
     * @param role     Block list key, such as {@code log}, used to pick suitable blocks.
     * @param allowOff Whether {@code off} may be picked.
     * @param current  Block shown now.
     * @param picked   Receives the chosen block.
     */
    JComponent blockPicker(String role, boolean allowOff, String current, Consumer<String> picked) {
        if (catalog.get() == null) {
            JTextField text = new JTextField(current);
            onCommit(document, text, typed -> {
                String trimmed = typed.trim();
                if (trimmed.isEmpty()) {
                    text.setText(current);
                } else if (!trimmed.equals(current)) {
                    picked.accept(trimmed);
                }
            });
            return text;
        }
        JButton button = new JButton(current);
        button.setHorizontalAlignment(JButton.LEFT);
        button.addActionListener(event -> showBlockList(button, role, allowOff, current, picked));
        Map<String, List<String>> states = catalog.get().states(role, current);
        if (states.isEmpty()) {
            return button;
        }
        JButton state = new JButton("State");
        state.setToolTipText("Growth stage, direction and other states of this block");
        state.addActionListener(event -> stateMenu(states, current, picked).show(state, 0, state.getHeight()));
        JPanel both = new JPanel(new BorderLayout(2, 0));
        both.add(button, BorderLayout.CENTER);
        both.add(state, BorderLayout.EAST);
        return both;
    }

    /**
     * A menu with the values of each of a block's states, the one in use marked.
     *
     * @param states  The states and their values, the usual one first.
     * @param current Block shown now, with any state it has.
     * @param picked  Receives the block with its new state.
     */
    static JPopupMenu stateMenu(Map<String, List<String>> states, String current, Consumer<String> picked) {
        JPopupMenu popup = new JPopupMenu();
        Map<String, String> given = BlockModels.properties(current);
        states.forEach((key, values) -> {
            JMenu menu = new JMenu(key.replace('_', ' '));
            for (String value : values) {
                JRadioButtonMenuItem item = new JRadioButtonMenuItem(value.replace('_', ' '),
                        value.equals(given.getOrDefault(key, values.get(0))));
                item.addActionListener(event -> {
                    Map<String, String> chosen = new LinkedHashMap<>(given);
                    chosen.put(key, value);
                    String text = chosen.entrySet().stream().map(Object::toString).collect(Collectors.joining(","));
                    picked.accept(bare(current) + "[" + text + "]");
                });
                menu.add(item);
            }
            popup.add(menu);
        });
        return popup;
    }

    private static String bare(String block) {
        int bracket = block.indexOf('[');
        return bracket < 0 ? block : block.substring(0, bracket);
    }

    /**
     * A searchable pop-up list of the blocks that suit a list, opened under its button.
     *
     * @param owner    Button the list opens under.
     * @param role     Block list key, such as {@code log}, used to pick suitable blocks.
     * @param allowOff Whether {@code off} may be picked.
     * @param current  Block shown now.
     * @param picked   Receives the chosen block.
     */
    private void showBlockList(JButton owner, String role, boolean allowOff, String current, Consumer<String> picked) {
        DefaultListModel<String> model = new DefaultListModel<String>();
        JTextField search = new JTextField();
        JList<String> list = new JList<>(model);
        Runnable filter = () -> {
            model.clear();
            if (allowOff && search.getText().isBlank()) {
                model.addElement("off");
            }
            model.addAll(catalog.get().suitable(role, search.getText()));
            list.setSelectedValue(bare(current), true);
        };
        filter.run();
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                filter.run();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                filter.run();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                filter.run();
            }
        });
        JPopupMenu popup = new JPopupMenu();
        Runnable choose = () -> {
            String value = list.getSelectedValue();
            popup.setVisible(false);
            if (value != null && !value.equals(bare(current))) {
                picked.accept(value);
            }
        };
        search.addActionListener(event -> {
            if (list.getSelectedValue() == null && !model.isEmpty()) {
                list.setSelectedIndex(0);
            }
            choose.run();
        });
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseReleased(java.awt.event.MouseEvent event) {
                choose.run();
            }
        });
        JPanel content = new JPanel(new BorderLayout(0, 4));
        content.add(search, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(Math.max(260, owner.getWidth()), 260));
        content.add(scroll, BorderLayout.CENTER);
        popup.add(content);
        popup.show(owner, 0, owner.getHeight());
        search.requestFocusInWindow();
    }

    /**
     * A block for a new row: the role's usual block when free, otherwise the first suitable block not yet listed.
     *
     * @param path   Path of the block list.
     * @param role   Block list key, such as {@code log}.
     * @param listed Blocks already in the list.
     */
    private String newBlock(String path, String role, Set<String> listed) {
        List<String> preferred = path.startsWith("decorators.moss.")
                ? List.of("moss_block", "mossy_cobblestone", "mossy_stone_bricks")
                : path.startsWith("decorators.fungus.") ? List.of("shelf_mushroom")
                : path.startsWith("decorators.lichen.")
                ? List.of("dead_tube_coral_wall_fan", "dead_brain_coral_wall_fan", "glow_lichen")
                : path.startsWith("decorators.vines.") ? List.of("vine", "weeping_vines", "sunflower") : List.of();
        List<String> known = catalog.get() == null ? null : catalog.get().suitable("any", "");
        for (String name : preferred) {
            if (!listed.contains(name) && (known == null || known.contains(name))) {
                return name;
            }
        }
        String usual = "short_grass";
        for (BlockRole candidate : BlockRole.values()) {
            if (candidate.jsonKey().equals(role)) {
                usual = TreeBlocks.oakDefaults().block(candidate);
            }
        }
        List<String> suitable = catalog.get() == null ? null : catalog.get().suitable(role, "");
        if (!listed.contains(usual) && (suitable == null || suitable.contains(usual))) {
            return usual;
        }
        if (suitable != null) {
            for (String name : suitable) {
                if (!listed.contains(name)) {
                    return name;
                }
            }
        }
        return usual;
    }
}
