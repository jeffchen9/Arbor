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

package com.jeffch.arbor.plugin.layers.editors;

import com.jeffch.arbor.plugin.layers.ArborTree;
import org.junit.jupiter.api.Test;
import org.pepsoft.worldpainter.layers.LayerEditor;
import org.pepsoft.worldpainter.layers.exporters.ExporterSettings;

import javax.swing.*;
import java.awt.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ArborTreeEditorTest {
    private int changes;

    @Test
    void everyControlReachesThePreviewAndNotTheLayer() throws Exception {
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        List<ArborTree.Design> designs = new ArrayList<>();
        for (String file : List.of("trees/apple.json", "bushes/fern_thicket.json", "cacti/cardon.json")) {
            designs.add(new ArborTree.Design(file, Files.readString(Path.of("presets", file)), 100, 100));
        }
        layer.setDesigns(designs);
        String saved = state(layer);
        ArborTreeEditor editor = new ArborTreeEditor();
        editor.setContext((LayerEditor.LayerEditorContext) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{LayerEditor.LayerEditorContext.class}, (proxy, method, args) -> {
                    changes++;
                    return null;
                }));
        editor.setLayer(layer);

        ExporterSettings first = editor.getSettings();
        assertEquals(saved, state((ArborTree) first.getLayer()));
        button(editor, "Add dead trees").doClick();
        List<Component> controls = new ArrayList<>();
        collect(editor, controls);
        // 14 sliders, 17 spinners, 6 checkboxes, 3 menus and 3 design tables.
        assertEquals(43, controls.size());
        for (Component control : controls) {
            String before = state((ArborTree) editor.getSettings().getLayer());
            int reported = changes;
            switch (control) {
                case JSlider slider -> slider.setValue(slider.getValue() == 0 ? 1 : slider.getValue() - 1);
                case JSpinner spinner -> spinner.setValue((Integer) spinner.getValue() + 1);
                case JCheckBox box -> box.doClick();
                case JComboBox<?> menu -> menu.setSelectedIndex(2);
                default -> ((JTable) control).setValueAt(50, 0, 1);
            }
            assertTrue(changes > reported, "not reported: " + control);
            editor.getSettings();
            // The settings WorldPainter already holds follow too.
            assertNotEquals(before, state((ArborTree) first.getLayer()), "not in the preview: " + control);
            if (control instanceof JCheckBox box && Set.of("Trees", "Bushes", "Cacti").contains(box.getText())) {
                box.doClick();
                assertEquals(before, state((ArborTree) editor.getSettings().getLayer()), "its designs come back");
            }
        }
        assertEquals(layer, first.getLayer(), "another ID grows other trees");
        assertEquals(saved, state(layer), "changed before OK");

        editor.commit();
        assertEquals(state((ArborTree) first.getLayer()), state(layer));
    }

    @Test
    void deadTreesHaveOnlyAButtonUntilTheyAreAdded() {
        ArborTreeEditor editor = new ArborTreeEditor();
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        editor.setLayer(layer);
        JButton add = button(editor, "Add dead trees");
        JButton more = button(editor, "More settings");
        JButton remove = button(editor, "Remove dead trees");
        Container group = more.getParent().getParent().getParent();
        Component details = group.getComponent(1);
        assertTrue(add.isVisible() && !group.isVisible());

        layer.setDeadTrees(new ArborTree.DeadTrees(40, 0, 0, 1, 2, 3, 4, 5, 6, 0, 0, 7, 0));
        editor.setLayer(layer);
        assertTrue(!add.isVisible() && group.isVisible() && !details.isVisible(), "a layer that has them");
        more.doClick();
        assertTrue(details.isVisible());
        remove.doClick();
        assertTrue(add.isVisible() && !group.isVisible());
    }

    @Test
    void onlyTickedKindsShowAndAreSaved() throws Exception {
        ArborTreeEditor editor = new ArborTreeEditor();
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        editor.setLayer(layer);
        List<JCheckBox> boxes = boxes(editor);
        List<JTable> tables = tables(editor);
        assertTrue(boxes.stream().noneMatch(JCheckBox::isSelected));
        assertTrue(tables.stream().noneMatch(ArborTreeEditorTest::shown));

        List<ArborTree.Design> designs = new ArrayList<>();
        for (String file : List.of("trees/apple.json", "bushes/fern_thicket.json")) {
            designs.add(new ArborTree.Design(file, Files.readString(Path.of("presets", file)), 100, 100));
        }
        layer.setDesigns(designs);
        editor.setLayer(layer);
        assertEquals(List.of(true, true, false), tables.stream().map(ArborTreeEditorTest::shown).toList());
        boxes.getFirst().doClick();
        assertEquals(List.of(false, true, false), tables.stream().map(ArborTreeEditorTest::shown).toList());
        editor.commit();
        assertEquals(designs.subList(1, 2), layer.getDesigns());
        boxes.get(1).doClick();
        assertFalse(editor.isCommitAvailable());
    }

    private static List<JCheckBox> boxes(Container editor) {
        List<Component> controls = new ArrayList<>();
        collect(editor, controls);
        return controls.stream().filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
                .filter(box -> Set.of("Trees", "Bushes", "Cacti").contains(box.getText())).toList();
    }

    private static List<JTable> tables(Container editor) {
        List<Component> controls = new ArrayList<>();
        collect(editor, controls);
        return controls.stream().filter(JTable.class::isInstance).map(JTable.class::cast).toList();
    }

    private static boolean shown(Component part) {
        return part == null || part.isVisible() && shown(part.getParent());
    }

    @Test
    void theWindowOpensTallWithoutASidewaysScrollbar() {
        ArborTreeEditor editor = new ArborTreeEditor();
        editor.setLayer(new ArborTree("Trees", Color.GREEN));
        SwingUtilities.updateComponentTreeUI(editor);
        editor.setSize(editor.getPreferredSize());
        boxes(editor).forEach(JCheckBox::doClick);
        editor.doLayout();
        JScrollPane scroll = (JScrollPane) editor.getComponent(0);
        scroll.doLayout();
        assertEquals(750, scroll.getHeight());
        assertFalse(scroll.getHorizontalScrollBar().isVisible());
    }

    @Test
    void removingDeadTreesLeavesNoneAndALayerSavedBeforeThemHasNone() throws Exception {
        ArborTree layer = new ArborTree("Trees", Color.GREEN);
        layer.setDesigns(List.of(new ArborTree.Design("apple.json", Files.readString(Path.of("presets/trees/apple.json")), 100, 100)));
        ArborTreeEditor editor = new ArborTreeEditor();
        editor.setLayer(layer);
        button(editor, "Add dead trees").doClick();
        editor.commit();
        assertEquals(10, layer.getDeadTrees().share());
        button(editor, "Remove dead trees").doClick();
        editor.commit();
        assertEquals(0, layer.getDeadTrees().share());

        // As an old save reads: the field is absent, so null.
        layer.setDeadTrees(null);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new ObjectOutputStream(bytes).writeObject(layer);
        ArborTree read = (ArborTree) new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())).readObject();
        assertEquals(ArborTree.DeadTrees.NONE, read.getDeadTrees());
    }

    private static JButton button(Container parent, String text) {
        return buttons(parent).filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static Stream<JButton> buttons(Container parent) {
        return Arrays.stream(parent.getComponents()).flatMap(child -> child instanceof JButton button ? Stream.of(button)
                : child instanceof Container container ? buttons(container) : Stream.empty());
    }

    private static void collect(Container parent, List<Component> controls) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JSlider || child instanceof JSpinner || child instanceof JCheckBox || child instanceof JComboBox
                    || child instanceof JTable) {
                controls.add(child);
            } else if (child instanceof Container container) {
                collect(container, controls);
            }
        }
    }

    private static String state(ArborTree layer) {
        return layer.getForest() + " " + layer.getDesigns() + layer.getBushDensity() + " " + layer.getCactusDensity() + layer.getSnow() + layer.getMoss() + layer.getFungus() + layer.getFungusTrees() + layer.getLichen() + layer.getLichenTrees() + layer.getDeadTrees()
                + layer.isKeepBiomes() + layer.isSurvival() + layer.isRootFlare();
    }
}
