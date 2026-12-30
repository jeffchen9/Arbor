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
import com.jeffch.arbor.plugin.layers.ArborTreeSettings;
import com.jeffch.arbor.preset.TreeSettings;
import org.jspecify.annotations.Nullable;
import org.pepsoft.worldpainter.layers.AbstractLayerEditor;
import org.pepsoft.worldpainter.layers.exporters.ExporterSettings;
import org.pepsoft.worldpainter.layers.renderers.PaintPicker;

import java.nio.file.Path;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The settings window of the Arbor tree layer, shown inside WorldPainter's Edit Layer dialog. Nothing reaches the layer
 * until {@link #commit()}.
 */
public final class ArborTreeEditor extends AbstractLayerEditor<ArborTree> {
    private static final int OPENING_HEIGHT = 750;

    private final JTextField name = new JTextField(20);
    private final PaintPicker paint = new PaintPicker();
    private final DesignList treeDesigns = new DesignList(TreeSettings.Kind.TREE);
    private final DesignList bushDesigns = new DesignList(TreeSettings.Kind.BUSH);
    private final DesignList cactusDesigns = new DesignList(TreeSettings.Kind.CACTUS);
    private final List<DesignList> kinds = List.of(treeDesigns, bushDesigns, cactusDesigns);
    private final Amount shyness = new Amount(1);
    private final Amount shade = new Amount(1);
    private final Amount windStrength = new Amount(0.3);
    private final JSpinner windDirection = spinner(0, 359);
    private final Amount gust = new Amount(1);
    private final Amount sunPull = new Amount(3);
    private final JSpinner sunDirection = spinner(0, 359);
    private final JSpinner sunHeight = spinner(5, 90);
    private final JSpinner slopeStart = spinner(1, 80);
    private final JSpinner density = spinner(1, 400);
    private final JSpinner bushDensity = spinner(1, 400);
    private final JSpinner cactusDensity = spinner(1, 400);
    private final JButton addDead = new JButton("Add dead trees");
    private final JButton moreDead = new JButton("More settings");
    private final JSpinner deadShare = spinner(1, 100);
    private final Amount deadBranches = new Amount(1);
    private final Amount deadGrowth = new Amount(1);
    private final JSpinner deadStanding = spinner(0, 100);
    private final JSpinner deadSnapped = spinner(0, 100);
    private final JSpinner deadUprooted = spinner(0, 100);
    private final JSpinner deadStumps = spinner(0, 100);
    private final JSpinner deadLeaning = spinner(0, 100);
    private final JSpinner highestBreak = spinner(5, 80);
    private final Amount trunkBreakage = new Amount(1);
    private final Amount branchBreakage = new Amount(1);
    private final JSpinner deadLeaves = spinner(0, 100);
    private final Amount deadBushes = new Amount(1);
    private final JPanel deadMain;
    private final JPanel deadDetails;
    private final JPanel dead = new JPanel(new BorderLayout());
    private final JPanel treeSettings;
    private final JPanel bushSettings;
    private final JPanel cactusSettings;
    private final JPanel bothSettings;
    private final Amount snow = new Amount(1);
    private final GrowthChoice moss = new GrowthChoice();
    private final GrowthChoice fungus = new GrowthChoice();
    private final JSpinner fungusTrees = spinner(0, 100);
    private final GrowthChoice lichen = new GrowthChoice();
    private final JSpinner lichenTrees = spinner(0, 100);
    private final JCheckBox keepBiomes = new JCheckBox("Keep the world's biomes");
    private final JCheckBox survival = new JCheckBox("Survival-friendly");
    private final JCheckBox rootFlare = new JCheckBox("Root flare");
    // One for the whole window: WorldPainter draws a change made during a redraw with the settings it already holds.
    private final ArborTreeSettings settings = new ArborTreeSettings();
    private @Nullable File folder;

    public ArborTreeEditor() {
        super();
        setLayout(new BorderLayout());
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        // All the settings together are taller than many screens.
        // Keeps the sections at their own height when few are shown.
        JPanel top = new JPanel(new BorderLayout());
        top.add(content, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(top, ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
            @Override
            public Dimension getPreferredSize() {
                // Wide enough for the hidden sections, as the window does not grow when one is shown.
                int width = Arrays.stream(content.getComponents()).mapToInt(part -> part.getPreferredSize().width).max()
                        .orElseThrow();
                return new Dimension(width
                        + getVerticalScrollBar().getPreferredSize().width, OPENING_HEIGHT);
            }
        };
        // Not null, which a change of look and feel would replace with a border.
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll);
        JPanel shown = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        kinds.forEach(list -> shown.add(list.use));
        content.add(group(null, "Name", name, "Paint", paint, "Add", shown));

        survival.setToolTipText("Only logs, wood and leaves that do not decay; bushes also keep their plants on the ground. Cacti do not change");
        rootFlare.setToolTipText("Flare trunk bases and grow each design's roots");
        keepBiomes.setToolTipText("Leave the biome under the trees as it is, ignoring the biome set in each design");
        treeSettings = group(null, "Density (trees per 1000 blocks)", density, "Crown shyness", shyness, "Shade", shade,
                "Trunk bases", rootFlare, "Trunks lean from (degrees)", slopeStart,
                "Wind strength", windStrength, "Wind direction (degrees)", windDirection, "Wind gusts", gust,
                "Sun pull", sunPull, "Sun direction (degrees)", sunDirection, "Sun height (degrees)", sunHeight,
                "Moss", moss, "Fungus", fungus, "Trees with fungus (%)", fungusTrees,
                "Lichen", lichen, "Trees with lichen (%)", lichenTrees,
                "Snow (needs the Frost layer)", snow, "",
                new JLabel("Only where Frost is painted. Not shown in the preview."));
        bushSettings = group(null, "Density (bushes per 1000 blocks)", bushDensity);
        cactusSettings = group(null, "Density (cacti per 1000 blocks)", cactusDensity);
        bothSettings = group("All designs", "Export as", survival, "Designs' biomes", keepBiomes);
        JButton removeDead = new JButton("Remove dead trees");
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttons.add(moreDead);
        buttons.add(removeDead);
        deadMain = group(null, "Dead trees (%)", deadShare, "Broken branches on the ground", deadBranches,
                "Fungus and moss", deadGrowth, "", buttons);
        deadDetails = group(null, "Standing (share)", deadStanding, "Snapped (share)", deadSnapped,
                "Uprooted (share)", deadUprooted, "Stump only (share)", deadStumps,
                "Leaning on other trees (%)", deadLeaning, "Highest break (% of trunk)", highestBreak,
                "Trunk breakage", trunkBreakage, "Branch breakage", branchBreakage,
                "With dead leaves (%)", deadLeaves, "Dead bushes", deadBushes);
        dead.setBorder(BorderFactory.createTitledBorder("Dead trees"));
        dead.add(deadMain, BorderLayout.NORTH);
        dead.add(deadDetails, BorderLayout.CENTER);
        addDead.addActionListener(e -> {
            deadShare.setValue(ArborTree.DeadTrees.DEFAULT_SHARE);
            showDead(true, false);
        });
        removeDead.addActionListener(e -> showDead(false, false));
        moreDead.addActionListener(e -> showDead(true, !deadDetails.isVisible()));
        deadBranches.setToolTipText("How many of the broken-off branches lie around the tree; the others are gone");
        highestBreak.setToolTipText("A snapped trunk breaks anywhere up to here, and a standing one above it or not at all");
        trunkBreakage.setToolTipText("Extra breaks along a fallen trunk");
        branchBreakage.setToolTipText("How many branches have broken off or left only a stub");
        deadLeaves.setToolTipText("How many of the dead trees keep some leaves, in the badlands color. Needs the designs' biomes");
        JPanel addButton = new JPanel(new FlowLayout(FlowLayout.LEFT));
        addButton.add(addDead);
        JPanel all = new JPanel(new BorderLayout());
        all.add(treeSettings, BorderLayout.NORTH);
        all.add(addButton, BorderLayout.CENTER);
        all.add(dead, BorderLayout.SOUTH);
        content.add(kind(treeDesigns, all));
        content.add(kind(bushDesigns, bushSettings));
        content.add(kind(cactusDesigns, cactusSettings));
        content.add(bothSettings);

        for (JCheckBox box : List.of(rootFlare, survival, keepBiomes)) {
            box.addItemListener(e -> settingsChanged());
        }
        survival.addItemListener(e -> setControlStates());
        keepBiomes.addItemListener(e -> setControlStates());
        moss.setToolTipText("Moss blocks in place of logs, more of them in shade. Survival-friendly trees have none");
        fungus.setToolTipText("Shelf mushrooms on the sides of logs, more of them in shade. Survival-friendly trees have none");
        fungusTrees.setToolTipText("How many of the trees have any fungus; the amount above is how much each of those has");
        fungus.mode.addItemListener(e -> setControlStates());
        lichen.setToolTipText("Dead coral fans on logs, more of them in shade. Survival-friendly trees have none");
        lichenTrees.setToolTipText("How many of the trees have any lichen; the amount above is how much each of those has");
        lichen.mode.addItemListener(e -> setControlStates());
        name.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                settingsChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                settingsChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                settingsChanged();
            }
        });
    }

    /**
     * A titled block with the designs of one kind above the settings that only they use.
     */
    private static JPanel kind(DesignList designs, JPanel settings) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder(designs.use.getText()));
        panel.add(designs, BorderLayout.CENTER);
        panel.add(settings, BorderLayout.SOUTH);
        panel.setVisible(false);
        designs.use.addItemListener(e -> panel.setVisible(designs.use.isSelected()));
        return panel;
    }

    private static void enable(Container group, boolean enabled) {
        for (Component part : group.getComponents()) {
            part.setEnabled(enabled);
            if (part instanceof Amount amount) {
                enable(amount, enabled);
            }
        }
    }

    private JSpinner spinner(int min, int max) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(min, min, max, 1));
        spinner.addChangeListener(e -> settingsChanged());
        return spinner;
    }

    /**
     * A titled block of labelled controls, given as label, control, label, control and so on.
     */
    private static JPanel group(@Nullable String title, Object... parts) {
        JPanel panel = new JPanel(new GridBagLayout());
        if (title != null) {
            panel.setBorder(BorderFactory.createTitledBorder(title));
        }
        GridBagConstraints at = new GridBagConstraints();
        at.insets = new Insets(2, 4, 2, 4);
        at.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < parts.length; i += 2) {
            at.gridy = i / 2;
            at.gridx = 0;
            at.weightx = 0;
            panel.add(new JLabel((String) parts[i]), at);
            at.gridx = 1;
            at.weightx = 1;
            panel.add((Component) parts[i + 1], at);
        }
        return panel;
    }

    @Override
    public ArborTree createLayer() {
        return new ArborTree("Arbor Tree Layer", new Color(0x2E7D32));
    }

    @Override
    public void setLayer(ArborTree layer) {
        super.setLayer(layer);
        reset();
    }

    @Override
    public void reset() {
        name.setText(layer.getName());
        paint.setPaint(layer.getPaint());
        paint.setOpacity(layer.getOpacity());
        for (DesignList list : kinds) {
            list.set(layer.getDesigns());
            list.use.setSelected(!list.model.rows.isEmpty());
        }
        ArborTree.Forest forest = layer.getForest();
        shyness.set(forest.crownShyness());
        shade.set(forest.shade());
        windStrength.set(forest.windStrength());
        windDirection.setValue(forest.windDirection());
        gust.set(forest.gust());
        sunPull.set(forest.sunPull());
        sunDirection.setValue(forest.sunDirection());
        sunHeight.setValue(forest.sunHeight());
        slopeStart.setValue(forest.slopeStart());
        density.setValue(forest.density());
        bushDensity.setValue(layer.getBushDensity());
        cactusDensity.setValue(layer.getCactusDensity());
        keepBiomes.setSelected(layer.isKeepBiomes());
        survival.setSelected(layer.isSurvival());
        rootFlare.setSelected(layer.isRootFlare());
        moss.set(layer.getMoss());
        fungus.set(layer.getFungus());
        fungusTrees.setValue(layer.getFungusTrees());
        lichen.set(layer.getLichen());
        lichenTrees.setValue(layer.getLichenTrees());
        snow.set(layer.getSnow());
        ArborTree.DeadTrees trees = layer.getDeadTrees();
        deadShare.setValue(trees.share() > 0 ? trees.share() : ArborTree.DeadTrees.DEFAULT_SHARE);
        deadBranches.set(trees.branchesOnGround());
        deadGrowth.set(trees.growth());
        deadStanding.setValue(trees.standing());
        deadSnapped.setValue(trees.snapped());
        deadUprooted.setValue(trees.uprooted());
        deadStumps.setValue(trees.stump());
        deadLeaning.setValue(trees.leaning());
        highestBreak.setValue(trees.highestBreak());
        trunkBreakage.set(trees.trunkBreakage());
        branchBreakage.set(trees.branchBreakage());
        deadLeaves.setValue(trees.leafy());
        deadBushes.set(trees.deadBushes());
        showDead(trees.share() > 0, false);
        setControlStates();
    }

    @Override
    public void commit() {
        kinds.forEach(DesignList::stopEditing);
        saveTo(layer);
    }

    private void saveTo(ArborTree layer) {
        if (!isCommitAvailable()) {
            throw new IllegalStateException("The layer needs a name and a design with a share above 0");
        }
        layer.setName(name.getText().trim());
        layer.setPaint(paint.getPaint());
        layer.setOpacity(paint.getOpacity());
        layer.setDesigns(kinds.stream().flatMap(list -> list.used().stream()).toList());
        layer.setKeepBiomes(keepBiomes.isSelected());
        layer.setSurvival(survival.isSelected());
        layer.setRootFlare(rootFlare.isSelected());
        layer.setMoss(moss.get());
        layer.setFungus(fungus.get());
        layer.setFungusTrees((Integer) fungusTrees.getValue());
        layer.setLichen(lichen.get());
        layer.setLichenTrees((Integer) lichenTrees.getValue());
        layer.setSnow(snow.get());
        layer.setDeadTrees(new ArborTree.DeadTrees(dead.isVisible() ? (Integer) deadShare.getValue() : 0,
                deadBranches.get(), deadGrowth.get(), (Integer) deadStanding.getValue(),
                (Integer) deadSnapped.getValue(), (Integer) deadUprooted.getValue(), (Integer) deadStumps.getValue(),
                (Integer) deadLeaning.getValue(), (Integer) highestBreak.getValue(), trunkBreakage.get(),
                branchBreakage.get(), (Integer) deadLeaves.getValue(), deadBushes.get()));
        layer.setBushDensity((Integer) bushDensity.getValue());
        layer.setCactusDensity((Integer) cactusDensity.getValue());
        layer.setForest(new ArborTree.Forest(shyness.get(), shade.get(), windStrength.get(),
                (Integer) windDirection.getValue(), gust.get(), sunPull.get(), (Integer) sunDirection.getValue(),
                (Integer) sunHeight.getValue(), (Integer) slopeStart.getValue(), (Integer) density.getValue()));
    }

    @Override
    public ExporterSettings getSettings() {
        ArborTree edited = layer.copyWithSameId();
        saveTo(edited);
        settings.setLayer(edited);
        return settings;
    }

    @Override
    public boolean isCommitAvailable() {
        return !name.getText().isBlank() && kinds.stream().flatMap(list -> list.used().stream())
                .mapToInt(ArborTree.Design::share).sum() > 0;
    }

    private void settingsChanged() {
        if (context != null) {
            context.settingsChanged();
        }
    }

    /**
     * Shows the dead trees' settings, or only the button that adds them.
     */
    private void showDead(boolean any, boolean details) {
        addDead.setVisible(!any);
        dead.setVisible(any);
        deadDetails.setVisible(details);
        moreDead.setText(details ? "Fewer settings" : "More settings");
        revalidate();
        settingsChanged();
    }

    private void setControlStates() {
        boolean trees = !treeDesigns.used().isEmpty();
        boolean bushes = !bushDesigns.used().isEmpty();
        boolean cacti = !cactusDesigns.used().isEmpty();
        enable(treeSettings, trees);
        addDead.setEnabled(trees);
        enable(deadMain, trees);
        enable(deadDetails, trees);
        enable(deadGrowth, trees && !survival.isSelected());
        enable(deadBushes, trees && !survival.isSelected());
        deadLeaves.setEnabled(trees && !survival.isSelected() && !keepBiomes.isSelected());
        for (GrowthChoice choice : List.of(moss, fungus, lichen)) {
            choice.setEnabled(trees && !survival.isSelected());
        }
        fungusTrees.setEnabled(trees && !survival.isSelected() && fungus.get().mode() == ArborTree.GrowthMode.EVERYWHERE);
        lichenTrees.setEnabled(trees && !survival.isSelected() && lichen.get().mode() == ArborTree.GrowthMode.EVERYWHERE);
        enable(bushSettings, bushes);
        enable(cactusSettings, cacti);
        enable(bothSettings, trees || bushes || cacti);
    }

    /**
     * Puts each chosen design in the list of its kind, whichever list's button was pressed.
     */
    private void addDesigns() {
        JFileChooser chooser = new JFileChooser(folder);
        chooser.setFileFilter(new FileNameExtensionFilter("Arbor designs (*.json)", "json"));
        chooser.setMultiSelectionEnabled(true);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        folder = chooser.getCurrentDirectory();
        for (File file : chooser.getSelectedFiles()) {
            String json = read(file);
            if (json != null) {
                add(new ArborTree.Design(file.getAbsolutePath(), json, 100, 100));
            }
        }
    }

    private void add(ArborTree.Design design) {
        TreeSettings.Kind kind = kindOf(design);
        DesignList list = kinds.stream().filter(one -> one.kind == kind).findFirst().orElseThrow();
        list.model.rows.add(design);
        list.use.setSelected(true);
        list.model.fireTableDataChanged();
    }

    private static TreeSettings.Kind kindOf(ArborTree.Design design) {
        return ArborTree.preset(Path.of(design.file()), design.json()).tree().kind();
    }

    /**
     * The design file's text, or null after telling the user why it could not be read or is not a valid design.
     */
    private @Nullable String read(File file) {
        try {
            String json = Files.readString(file.toPath());
            ArborTree.preset(file.toPath(), json).unpicked().ifPresent(message -> {
                throw new IllegalArgumentException(message);
            });
            return json;
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(this, "Could not add " + file + ":\n" + e.getMessage(), "Design not added",
                    JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    /**
     * A slider from 0 to a maximum, in hundredths, with its value beside it.
     */
    private final class Amount extends JPanel {
        private final JSlider slider;
        private final JLabel value = new JLabel("0.00");

        Amount(double max) {
            super(new FlowLayout(FlowLayout.LEFT, 0, 0));
            slider = new JSlider(0, (int) Math.round(max * 100), 0);
            slider.addChangeListener(e -> {
                value.setText(String.format("%.2f", get()));
                settingsChanged();
            });
            add(slider);
            add(value);
        }

        double get() {
            return slider.getValue() / 100.0;
        }

        void set(double amount) {
            slider.setValue((int) Math.round(amount * 100));
        }
    }

    /**
     * Which trees get a growth, and how much of it when the layer sets it.
     */
    private final class GrowthChoice extends JPanel {
        private final JComboBox<ArborTree.GrowthMode> mode = new JComboBox<>(ArborTree.GrowthMode.values());
        private final Amount amount = new Amount(1);

        GrowthChoice() {
            super(new FlowLayout(FlowLayout.LEFT, 0, 0));
            mode.addItemListener(e -> {
                setEnabled(isEnabled());
                settingsChanged();
            });
            add(mode);
            add(amount);
        }

        ArborTree.Growth get() {
            return new ArborTree.Growth((ArborTree.GrowthMode) mode.getSelectedItem(), amount.get());
        }

        void set(ArborTree.Growth growth) {
            mode.setSelectedItem(growth.mode());
            amount.set(growth.amount());
        }

        @Override
        public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            mode.setEnabled(enabled);
            ArborTreeEditor.enable(amount, enabled && mode.getSelectedItem() == ArborTree.GrowthMode.EVERYWHERE);
        }

        @Override
        public void setToolTipText(String text) {
            super.setToolTipText(text);
            mode.setToolTipText(text);
        }
    }

    /**
     * The layer's designs of one kind, with the buttons that change them.
     */
    private final class DesignList extends JPanel {
        private final TreeSettings.Kind kind;
        private final DesignTable model;
        private final JTable table;
        /**
         * Whether the layer has this kind at all; without it, its designs are left out and its section is hidden.
         */
        private final JCheckBox use;
        private final JButton remove = new JButton("Remove");
        private final JButton reload = new JButton("Reload from file");

        DesignList(TreeSettings.Kind kind) {
            super(new BorderLayout());
            this.kind = kind;
            use = new JCheckBox(switch (kind) {
                case TREE -> "Trees";
                case BUSH -> "Bushes";
                case CACTUS -> "Cacti";
            });
            use.addItemListener(e -> {
                setControlStates();
                settingsChanged();
            });
            model = new DesignTable(kind);
            table = new JTable(model);
            table.getSelectionModel().addListSelectionListener(e -> selectionChanged());
            table.putClientProperty("terminateEditOnFocusLost", true);
            table.getColumnModel().getColumn(0).setPreferredWidth(220);
            if (kind == TreeSettings.Kind.BUSH) {
                table.setToolTipText("Sprawl: how far each bush spreads, from 10 (tight clumps) to 300 (joined thickets)");
            }
            JScrollPane scroll = new JScrollPane(table);
            scroll.setPreferredSize(new Dimension(420, 85));
            JButton addDesign = new JButton("Add...");
            addDesign.addActionListener(e -> addDesigns());
            remove.addActionListener(e -> removeSelected());
            reload.addActionListener(e -> reloadSelected());
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
            buttons.add(addDesign);
            buttons.add(remove);
            buttons.add(reload);
            add(scroll, BorderLayout.CENTER);
            add(buttons, BorderLayout.SOUTH);
            selectionChanged();
            model.addTableModelListener(e -> {
                setControlStates();
                settingsChanged();
            });
        }

        void set(List<ArborTree.Design> designs) {
            model.rows = new ArrayList<>(designs.stream().filter(design -> kindOf(design) == kind).toList());
            model.fireTableDataChanged();
        }

        List<ArborTree.Design> used() {
            return use.isSelected() ? model.rows : List.of();
        }

        private void selectionChanged() {
            boolean selected = table.getSelectedRowCount() > 0;
            remove.setEnabled(selected);
            reload.setEnabled(selected);
        }

        private void removeSelected() {
            stopEditing();
            int[] selected = table.getSelectedRows();
            for (int i = selected.length - 1; i >= 0; i--) {
                model.rows.remove(selected[i]);
            }
            model.fireTableDataChanged();
        }

        private void reloadSelected() {
            stopEditing();
            int[] selected = table.getSelectedRows();
            // From the last, so a design that turned into another kind can leave for its list.
            for (int i = selected.length - 1; i >= 0; i--) {
                ArborTree.Design design = model.rows.get(selected[i]);
                String json = read(new File(design.file()));
                if (json == null) {
                    continue;
                }
                ArborTree.Design read = new ArborTree.Design(design.file(), json, design.share(), design.sprawl());
                if (kindOf(read) == kind) {
                    model.rows.set(selected[i], read);
                    model.fireTableRowsUpdated(selected[i], selected[i]);
                } else {
                    model.rows.remove(selected[i]);
                    model.fireTableRowsDeleted(selected[i], selected[i]);
                    ArborTreeEditor.this.add(read);
                }
            }
        }

        void stopEditing() {
            if (table.isEditing()) {
                table.getCellEditor().stopCellEditing();
            }
        }
    }

    private static final class DesignTable extends AbstractTableModel {
        private static final String[] COLUMNS = {"Design", "Share", "%", "Sprawl %"};
        private final TreeSettings.Kind kind;
        private List<ArborTree.Design> rows = new ArrayList<>();

        /**
         * @param kind The kind listed; only bushes show a sprawl.
         */
        DesignTable(TreeSettings.Kind kind) {
            this.kind = kind;
        }

        int totalShare() {
            return rows.stream().mapToInt(ArborTree.Design::share).sum();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return kind == TreeSettings.Kind.BUSH ? 4 : 3;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 1 || column == 3 ? Integer.class : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 1 || column == 3;
        }

        @Override
        public Object getValueAt(int row, int column) {
            ArborTree.Design design = rows.get(row);
            return switch (column) {
                case 0 -> new File(design.file()).getName().replaceFirst("(?i)\\.json$", "");
                case 1 -> design.share();
                case 2 -> totalShare() == 0 ? "0%" : Math.round(100.0 * design.share() / totalShare()) + "%";
                default -> design.sprawl();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (!(value instanceof Integer number)) {
                return; // An emptied cell keeps its old value.
            }
            ArborTree.Design design = rows.get(row);
            rows.set(row, column == 1
                    ? new ArborTree.Design(design.file(), design.json(), Math.clamp(number, 0, 1000), design.sprawl())
                    : new ArborTree.Design(design.file(), design.json(), design.share(), Math.clamp(number, 10, 300)));
            // Every row's percentage depends on every share; the selection survives a rows-updated event.
            fireTableRowsUpdated(0, rows.size() - 1);
        }
    }
}
