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
import com.jeffch.arbor.preset.SettingField;
import tools.jackson.databind.JsonNode;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.jeffch.arbor.viewer.ui.UiParts.capped;

/**
 * The Information tab: optional facts about the species, such as its scientific name. None of them changes the tree.
 */
final class InformationPage extends JPanel {
    private static final String NOT_SET = "Not set";
    private final PresetDocument document;
    private final Runnable edited;

    /**
     * @param edited Told after each change.
     */
    InformationPage(PresetDocument document, Runnable edited) {
        this.document = document;
        this.edited = edited;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setAlignmentX(LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        for (SettingField field : document.informationFields()) {
            boolean list = field.kind() == SettingField.Kind.TEXTS;
            JComponent control = field.kind() == SettingField.Kind.CHOICE ? choice(field) : text(field, list);
            control.setName(field.path());
            control.setToolTipText(SettingNames.description(field.path()));
            JLabel name = new JLabel(SettingNames.of(field.path()) + (list ? " (separate with commas)" : ""));
            name.setLabelFor(control);
            JPanel row = new JPanel(new BorderLayout(0, 2));
            row.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
            row.add(name, BorderLayout.NORTH);
            row.add(control, BorderLayout.CENTER);
            add(capped(row));
        }
    }

    private JTextField text(SettingField field, boolean list) {
        JTextField text = new JTextField(shown(field.path()));
        SettingsPanel.onCommit(document, text, typed -> {
            List<String> parts = (list ? Arrays.stream(typed.split(",")) : Arrays.stream(new String[]{typed}))
                    .map(String::trim).filter(part -> !part.isEmpty()).toList();
            String tidy = String.join(", ", parts);
            text.setText(tidy);
            if (tidy.equals(shown(field.path()))) {
                return;
            }
            if (parts.isEmpty()) {
                document.clear(field.path());
            } else if (list) {
                document.setTexts(field.path(), parts);
            } else {
                document.setText(field.path(), tidy);
            }
            edited.run();
        });
        return text;
    }

    private JComboBox<String> choice(SettingField field) {
        List<String> options = new ArrayList<>(List.of(NOT_SET));
        field.options().forEach(option -> options.add(Character.toUpperCase(option.charAt(0)) + option.substring(1)));
        JComboBox<String> box = new JComboBox<>(options.toArray(String[]::new));
        box.setSelectedIndex(field.options().indexOf(shown(field.path())) + 1);
        box.addActionListener(event -> {
            int picked = box.getSelectedIndex() - 1;
            if (picked < 0) {
                document.clear(field.path());
            } else {
                document.setText(field.path(), field.options().get(picked));
            }
            edited.run();
        });
        return box;
    }

    /**
     * The stored value as the page shows it, with a list's entries joined by commas; empty when it is not set.
     */
    private String shown(String path) {
        JsonNode value = document.value(path);
        if (value == null) {
            return "";
        }
        if (!value.isArray()) {
            return value.asString();
        }
        List<String> parts = new ArrayList<>();
        value.forEach(part -> parts.add(part.asString()));
        return String.join(", ", parts);
    }
}
