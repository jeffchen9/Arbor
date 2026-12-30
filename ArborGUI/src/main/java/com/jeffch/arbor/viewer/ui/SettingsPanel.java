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
import com.jeffch.arbor.preset.TreeSettings;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.viewer.minecraft.BlockCatalog;
import com.jeffch.arbor.viewer.minecraft.TintColors;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.*;

import static com.jeffch.arbor.viewer.ui.UiParts.row;

/**
 * Live editors for every preset setting, split into tree, voxelizer and export tabs. Lays out the pages and wires
 * together the sections ({@link SettingsSections}), setting rows ({@link FieldControls}) and block choosers
 * ({@link BlockPickers}) that fill them. Runs on the Swing thread.
 */
public final class SettingsPanel extends JPanel {
    /**
     * The pages, in their order as tabs or side by side.
     */
    public static final List<String> PAGES = List.of("Tree", "Voxelizer", "Biome", "Decorators", "Information",
            "Environment", "Export");
    public static final String ENVIRONMENT_PREVIEW = "Environment Preview";
    static final Color KEY_COLOR = UiParts.MUTED;
    static final Color ERROR_COLOR = UiParts.ERROR;
    private static final Color WARNING_COLOR = UiParts.WARNING;
    private static final Color DROP_COLOR = UiParts.ACCENT;
    private static final String COMMITTED = "arbor.committed";
    private final PresetDocument document;
    private final Runnable regenerate;
    private final Runnable statusChanged;
    private final ExportControls exportControls;
    private final BlockPickers blocks;
    private final SettingsSections sections;
    private final Consumer<String> startFrom;
    private final Consumer<Boolean> viewChosen;
    private final JTextArea problem = wrappedText(ERROR_COLOR);
    private final JTextArea unknownBlocks = wrappedText(WARNING_COLOR);
    private final Body treeBody = new Body();
    private final Body voxelBody = new Body();
    private final JScrollPane treeScroll = new JScrollPane(treeBody);
    private final JScrollPane voxelScroll = new JScrollPane(voxelBody);
    private final JPanel pagesHolder = new JPanel(new BorderLayout());
    private final Body biomeBody = new Body();
    private final JScrollPane biomeScroll = new JScrollPane(biomeBody);
    private final Body decoratorBody = new Body();
    private final JScrollPane decoratorScroll = new JScrollPane(decoratorBody);
    private final Body informationBody = new Body();
    private final JScrollPane informationScroll = new JScrollPane(informationBody);
    /**
     * Holds the Environment page, which belongs to the preview rather than the design: see {@link #showEnvironment}.
     */
    private final JPanel environmentPage = new JPanel(new BorderLayout());
    private final Set<String> expanded = new HashSet<>(Set.of("Conquest Reforged"));
    private final List<Runnable> refreshers = new ArrayList<>();
    private Consumer<double[][]> profileShown = points -> {
    };
    private IntConsumer leavesShown = mask -> {
    };
    private IntConsumer levelShown = level -> {
    };
    private DoubleSupplier treeSize = () -> 0;
    private boolean simpleView;
    private BlockCatalog catalog;
    private TintColors tints = new TintColors(null);

    /**
     * @param document      Preset being edited.
     * @param regenerate    Asks for a new tree after an edit.
     * @param statusChanged Told whenever the saved state or validity may have changed.
     */
    public SettingsPanel(PresetDocument document, Runnable regenerate, Runnable statusChanged) {
        this(document, regenerate, statusChanged, name -> {
        }, false, view -> {
        });
    }

    /**
     * @param document      Preset being edited.
     * @param regenerate    Asks for a new tree after an edit.
     * @param statusChanged Told whenever the saved state or validity may have changed.
     * @param startFrom     Asked to start over from a bundled preset.
     * @param startSimple   Whether the Tree tab opens in the Simple view.
     * @param viewChosen    Told when the user picks a view; true is Simple.
     */
    public SettingsPanel(PresetDocument document, Runnable regenerate, Runnable statusChanged, Consumer<String> startFrom,
                         boolean startSimple, Consumer<Boolean> viewChosen) {
        super(new BorderLayout());
        this.document = document;
        this.regenerate = regenerate;
        this.statusChanged = statusChanged;
        this.startFrom = startFrom;
        this.viewChosen = viewChosen;
        simpleView = startSimple;
        exportControls = new ExportControls(document);
        blocks = new BlockPickers(document, () -> catalog, this::edited, this::structuralLater);
        BlockRuleEditor ruleEditor = new BlockRuleEditor(document,
                (role, current, picked) -> blocks.blockPicker(role, false, current, picked),
                path -> blocks.weightsControl(document.field(path)), this::structuralLater, this::edited);
        FieldControls fields = new FieldControls(document, ruleEditor, blocks, expanded, refreshers,
                () -> treeSize.getAsDouble(), points -> profileShown.accept(points), this::edited, this::structuralLater);
        sections = new SettingsSections(document, fields, ruleEditor, treeBody, decoratorBody, expanded,
                mask -> leavesShown.accept(mask), level -> levelShown.accept(level), this::refresh, this::structuralLater);
        // Whether there are unsaved changes shows as * in the window title; Revert is in the File menu.
        add(problem, BorderLayout.NORTH);
        for (JScrollPane scroll : List.of(treeScroll, voxelScroll, biomeScroll, decoratorScroll, informationScroll)) {
            scroll.getVerticalScrollBar().setUnitIncrement(18);
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        }
        add(pagesHolder, BorderLayout.CENTER);
        showPages(null);
        rebuild();
    }

    private TreeSettings.Kind kind() {
        return document.preset().tree().kind();
    }

    /**
     * A bush's or cactus's blocks are all on its first page.
     */
    private boolean unused(String page) {
        return kind() != TreeSettings.Kind.TREE && (page.equals("Voxelizer") || page.equals("Decorators"));
    }

    /**
     * The name a page is shown under. A bush's first page is called Bush and a cactus's Cactus; it is still {@code Tree} everywhere else, so
     * remembered split-screen choices carry over.
     *
     * @param page One of {@link #PAGES}.
     */
    public String label(String page) {
        return page.equals("Tree") ? kind().toString() : page;
    }

    /**
     * A page under its name, with a rule below the name.
     *
     * @param name    Page name.
     * @param page    Page contents.
     * @param outline Line setting the page off from its neighbors.
     */
    private static JPanel titled(String name, JComponent page, javax.swing.border.Border outline) {
        JLabel title = new JLabel(name);
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        JPanel titled = new JPanel(new BorderLayout());
        titled.setBorder(outline);
        titled.add(title, BorderLayout.NORTH);
        titled.add(page, BorderLayout.CENTER);
        return titled;
    }

    /**
     * A number box whose arrows move between neat values. It accepts anything from min to max when typed.
     *
     * @param value    Starting value.
     * @param min      Lowest allowed value.
     * @param max      Highest allowed value.
     * @param scale    Steps the arrows move between.
     * @param whole    Whether only whole numbers are allowed.
     * @param onChange Told each new value.
     */
    static JSpinner spinner(double value, double min, double max, SliderScale scale, boolean whole,
                            DoubleConsumer onChange) {
        Double low = Double.isFinite(min) ? Double.valueOf(min) : null;
        Double high = Double.isFinite(max) ? Double.valueOf(max) : null;
        double shown = low != null ? Math.max(low, value) : value;
        shown = high != null ? Math.min(high, shown) : shown;
        SpinnerNumberModel model = new SpinnerNumberModel(Double.valueOf(shown), low, high, Double.valueOf(scale.step())) {
            @Override
            public Object getNextValue() {
                double current = getNumber().doubleValue();
                return high != null && current >= high ? null
                        : Double.valueOf(high == null ? scale.stepUp(current) : Math.min(high, scale.stepUp(current)));
            }

            @Override
            public Object getPreviousValue() {
                double current = getNumber().doubleValue();
                return low != null && current <= low ? null
                        : Double.valueOf(low == null ? scale.stepDown(current) : Math.max(low, scale.stepDown(current)));
            }
        };
        JSpinner spinner = new JSpinner(model);
        spinner.setEditor(new JSpinner.NumberEditor(spinner, whole ? "0" : "0.####"));
        spinner.addChangeListener(event -> onChange.accept(((Number) spinner.getValue()).doubleValue()));
        return spinner;
    }

    /**
     * Applies typed text on Enter or when the field loses focus.
     *
     * @param document Preset whose undo history gets a step for each applied edit.
     * @param text     Text field to watch.
     * @param commit   Receives the text.
     */
    static void onCommit(PresetDocument document, JTextField text, Consumer<String> commit) {
        Runnable apply = () -> {
            text.putClientProperty(COMMITTED, text.getText());
            commit.accept(text.getText());
            // A finished text edit is an undo step of its own, even when a click on another control is what finished it.
            // Queued, so an edit that applies itself later is in.
            SwingUtilities.invokeLater(document::commit);
        };
        text.addActionListener(event -> apply.run());
        text.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent event) {
                text.putClientProperty(COMMITTED, text.getText());
            }

            @Override
            public void focusLost(FocusEvent event) {
                // Unchanged text is not applied again: undo removes fields, which must not write their old text back.
                if (!text.getText().equals(text.getClientProperty(COMMITTED))) {
                    apply.run();
                }
            }
        });
    }

    /**
     * Takes back typing that has not been applied yet, and returns whether there was any.
     *
     * @param focused The component with the keyboard.
     */
    public static boolean dropTyping(Component focused) {
        if (focused instanceof JFormattedTextField number && number.getFormatter() != null) {
            String applied;
            try {
                applied = number.getFormatter().valueToString(number.getValue());
            } catch (ParseException e) {
                return false;
            }
            if (applied.equals(number.getText())) {
                return false;
            }
            number.setValue(number.getValue());
            number.setText(applied);
            return true;
        }
        if (focused instanceof JTextField text && text.getClientProperty(COMMITTED) instanceof String applied
                && !applied.equals(text.getText())) {
            text.setText(applied);
            return true;
        }
        return false;
    }

    /**
     * Wrapping read-only text with a little padding.
     *
     * @param color Text color.
     */
    private static JTextArea wrappedText(Color color) {
        JTextArea area = UiParts.textBlock(color);
        area.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        return area;
    }

    /**
     * Lays out the pages: Tree, Voxelizer, Biome, Decorators and Information as tabs, or any of them side by side, each under
     * its name, for a wide editor window when the 3D view has a window of its own.
     *
     * @param sideBySide The pages to show side by side, in their usual order whatever order these come in; null for the
     *                   tabs.
     */
    public void showPages(Set<String> sideBySide) {
        List<JComponent> pages = List.of(treeScroll, voxelScroll, biomeScroll, decoratorScroll, informationScroll,
                environmentPage, exportControls);
        pagesHolder.removeAll();
        // Side by side, the scroll panes' own boxes would double up with the lines between pages, and Export has none,
        // so only the lines below drawn here frame the pages.
        for (JScrollPane scroll : List.of(treeScroll, voxelScroll, biomeScroll, decoratorScroll, informationScroll)) {
            scroll.setBorder(sideBySide == null ? UIManager.getBorder("ScrollPane.border") : null);
        }
        Color line = UIManager.getColor("Component.borderColor");
        if (sideBySide == null) {
            // When the pane is narrow, the tabs wrap onto a second row rather than hiding behind scroll arrows. Export and
            // the Environment Preview are steps of their own rather than more settings, so on one screen each takes the pane
            // in their place: see showExport and showEnvironmentPreview.
            JTabbedPane design = new JTabbedPane();
            design.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);
            for (int i = 0; i < 5; i++) {
                if (!unused(PAGES.get(i))) {
                    design.addTab(label(PAGES.get(i)), pages.get(i));
                }
            }
            pagesHolder.add(design, BorderLayout.CENTER);
        } else {
            // ponytail: equal widths; give each page its own divider if people want to size them.
            JPanel row = new JPanel(new GridLayout(1, 0));
            for (int i = 0; i < PAGES.size(); i++) {
                // The Environment Preview is a pane of its own, see showEnvironmentPreview.
                if (sideBySide.contains(PAGES.get(i)) && !PAGES.get(i).equals("Environment") && !unused(PAGES.get(i))) {
                    // A line on every page's left, the first one included, so the controls beside it are set off the same way.
                    row.add(titled(label(PAGES.get(i)), pages.get(i), BorderFactory.createMatteBorder(0, 1, 0, 0, line)));
                }
            }
            if (row.getComponentCount() == 0) {
                JLabel hint = new JLabel("Turn on " + label("Tree") + ", Voxelizer, Biome, Decorators, Information or Export with the buttons on the right edge.");
                hint.setForeground(UiParts.MUTED);
                hint.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
                hint.setVerticalAlignment(SwingConstants.TOP);
                row.add(hint);
            }
            pagesHolder.add(row, BorderLayout.CENTER);
        }
        pagesHolder.revalidate();
        pagesHolder.repaint();
    }

    /**
     * Sets up the Environment page. It is the editor's, not the design's, so it comes from outside and nothing
     * on it marks the design changed. Its wind and sun can be baked into exported trees; call
     * {@link #environmentChanged} whenever it changes.
     *
     * @param page        The Environment page.
     * @param environment The environment the page shows.
     */
    public void showEnvironment(JComponent page, Supplier<com.jeffch.arbor.preset.Environment> environment) {
        environmentPage.removeAll();
        environmentPage.add(page, BorderLayout.CENTER);
        environmentPage.revalidate();
        environmentPage.repaint();
        exportControls.useEnvironment(environment);
    }

    /**
     * Updates the Export page's summary of the wind and sun it bakes in.
     */
    public void environmentChanged() {
        exportControls.refresh();
    }

    /**
     * On one screen, shows the Export page in place of the settings tabs.
     */
    public void showExport() {
        pagesHolder.removeAll();
        pagesHolder.add(titled("Export", exportControls, BorderFactory.createEmptyBorder()), BorderLayout.CENTER);
        pagesHolder.revalidate();
        pagesHolder.repaint();
    }

    /**
     * Shows the Environment Preview page alone in the pane, in place of the settings or Export.
     */
    public void showEnvironmentPreview() {
        pagesHolder.removeAll();
        pagesHolder.add(titled(ENVIRONMENT_PREVIEW, environmentPage, BorderFactory.createEmptyBorder()),
                BorderLayout.CENTER);
        pagesHolder.revalidate();
        pagesHolder.repaint();
    }

    /**
     * Goes back one step in the design's history and redraws the settings.
     */
    public void undo() {
        historyStep(document::undo);
    }

    /**
     * Goes forward again after an undo.
     */
    public void redo() {
        historyStep(document::redo);
    }

    private void historyStep(Runnable step) {
        // Redrawing removes the focused field, which must not then apply the text it still shows.
        if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextField text) {
            text.putClientProperty(COMMITTED, text.getText());
        }
        structural(step);
    }

    /**
     * Waits for a running export to stop cleanly.
     */
    public void close() throws InterruptedException {
        exportControls.close();
    }

    public boolean exporting() {
        return exportControls.running();
    }

    /**
     * Discards edits and redraws the settings.
     */
    public void revert() {
        structural(document::revert);
    }

    /**
     * Shows what the newest tree received.
     *
     * @param context What the newest tree received.
     */
    public void showContext(Context context) {
        boolean first = catalog == null && context.catalog() != null || context.tints() != null && tints != context.tints();
        catalog = context.catalog();
        if (context.tints() != null) {
            tints = context.tints();
        }
        // Only a problem is worth the space: the blocks in use are already in the settings below.
        unknownBlocks.setText(context.unknownBlocks().isEmpty() ? ""
                : "Unknown blocks: " + String.join(", ", context.unknownBlocks()));
        unknownBlocks.setVisible(!unknownBlocks.getText().isEmpty());
        if (first) {
            rebuild();
        }
    }

    /**
     * Rebuilds after the document changed outside this panel.
     */
    public void reloaded() {
        rebuild();
    }

    /**
     * Updates the error text.
     */
    public void refresh() {
        String text = document.error();
        if (text == null && document.changedOnDisk()) {
            text = "The file changed on disk. Revert to load it.";
        }
        if (text == null && !document.unknown().isEmpty()) {
            text = "Ignored unknown settings (kept when saving): " + String.join(", ", document.unknown());
        }
        problem.setForeground(document.error() != null ? ERROR_COLOR : WARNING_COLOR);
        problem.setText(text == null ? "" : text);
        problem.setVisible(text != null);
        exportControls.refresh();
        refreshers.forEach(Runnable::run);
        statusChanged.run();
    }

    /**
     * After a value changes: updates the status and, when the preset is still valid, asks for a new tree.
     */
    private void edited() {
        refresh();
        if (document.error() == null) {
            regenerate.run();
        }
    }

    /**
     * Runs an edit that changes which rows exist, then redraws them.
     *
     * @param edit Edit to run.
     */
    private void structural(Runnable edit) {
        edit.run();
        rebuild();
        if (document.error() == null) {
            regenerate.run();
        }
    }

    /**
     * Runs after the current event, so the control that fired it is not removed while still handling it.
     *
     * @param edit Edit to run.
     */
    private void structuralLater(Runnable edit) {
        SwingUtilities.invokeLater(() -> structural(edit));
    }

    /**
     * Rebuilds every tab from the document, keeping each tab's scroll position and open sections.
     */
    private void rebuild() {
        int treeY = treeScroll.getVerticalScrollBar().getValue();
        int voxelY = voxelScroll.getVerticalScrollBar().getValue();
        int decoratorY = decoratorScroll.getVerticalScrollBar().getValue();
        refreshers.clear();
        sections.clearRows();
        treeBody.removeAll();
        voxelBody.removeAll();
        decoratorBody.removeAll();
        biomeBody.removeAll();
        BiomePage biome = new BiomePage(tints, document.value("tree.biome") == null ? null
                : document.value("tree.biome").asString(), picked -> structuralLater(() -> {
            if (picked == null) {
                document.clear("tree.biome");
            } else {
                document.setText("tree.biome", picked);
            }
        }));
        biome.setAlignmentX(LEFT_ALIGNMENT);
        biomeBody.add(biome);
        informationBody.removeAll();
        // Information never changes the tree, so it asks for no new one.
        informationBody.add(new InformationPage(document, this::refresh));
        if (kind() != TreeSettings.Kind.TREE) {
            treeBody.add(new BushPanel(document, this::edited));
            sections.addSections(treeBody, usedSections(document));
            JButton addLayer = new JButton("Add plant layer");
            addLayer.addActionListener(event -> structuralLater(document::addLayer));
            treeBody.add(row(addLayer));
        } else {
            addTreePages();
        }
        refresh();
        treeBody.revalidate();
        voxelBody.revalidate();
        decoratorBody.revalidate();
        biomeBody.revalidate();
        informationBody.revalidate();
        treeBody.repaint();
        voxelBody.repaint();
        decoratorBody.repaint();
        biomeBody.repaint();
        informationBody.repaint();
        SwingUtilities.invokeLater(() -> {
            treeScroll.getVerticalScrollBar().setValue(treeY);
            voxelScroll.getVerticalScrollBar().setValue(voxelY);
            decoratorScroll.getVerticalScrollBar().setValue(decoratorY);
        });
    }

    /**
     * The parts of the voxelizer's settings a bush or cactus uses: its blocks and its plant layers.
     */
    public static List<PresetDocument.Section> usedSections(PresetDocument document) {
        boolean cactus = document.preset().tree().cactus() != null;
        Set<String> used = cactus ? Set.of("log", "name", "enabled", "treeChance", "blocks", "chance", "side", "height",
                "doubleHalf", "onTop") : Set.of("fence", "gate", "leaves", "name", "enabled", "treeChance", "blocks", "chance", "doubleHalf",
                "onTop");
        List<PresetDocument.Section> kept = new ArrayList<>();
        for (PresetDocument.Section section : document.sections(true)) {
            if (section.title().equals("Blocks") || section.title().startsWith("Plant layer: ")) {
                List<SettingField> fields = section.groups().stream().flatMap(group -> group.fields().stream())
                        .filter(field -> used.contains(field.key())).toList();
                kept.add(new PresetDocument.Section(cactus && section.title().equals("Blocks") ? "Body" : section.title(),
                        List.of(new PresetDocument.Group("", fields))));
            }
        }
        return kept;
    }

    private void addTreePages() {
        VoxelSettings.Mode mode = document.preset().shapes().mode();
        if (mode != VoxelSettings.Mode.ADVANCED) {
            JTextArea notice = wrappedText(KEY_COLOR);
            notice.setText((mode == VoxelSettings.Mode.SURVIVAL ? "Survival" : "Conquest Reforged")
                    + " trees have no decorators. Any decorators are kept for Advanced mode.");
            notice.setAlignmentX(LEFT_ALIGNMENT);
            decoratorBody.add(notice);
        } else {
            sections.addSections(decoratorBody, document.decoratorSections());
            decoratorBody.add(sections.addDecoratorRow());
        }
        treeBody.add(viewSwitch());
        if (simpleView) {
            treeBody.add(new SimpleTreePanel(document, this::edited, startFrom));
        } else {
            if (document.simpleActive()) {
                JButton reset = new JButton("Reset sliders");
                reset.addActionListener(event -> structuralLater(document::resetSimple));
                treeBody.add(row(new JLabel("Simple sliders are adjusting this tree."), reset));
            }
            sections.addLevelControls(treeBody);
            sections.addSections(treeBody, document.sections(false));
        }
        sections.reportLevel();
        voxelBody.add(modeSwitch());
        unknownBlocks.setAlignmentX(LEFT_ALIGNMENT);
        unknownBlocks.setVisible(!unknownBlocks.getText().isEmpty());
        voxelBody.add(unknownBlocks);
        sections.addSections(voxelBody, document.sections(true));
        if (mode == VoxelSettings.Mode.ADVANCED) {
            JButton addLayer = new JButton("Add plant layer");
            addLayer.addActionListener(event -> structuralLater(document::addLayer));
            voxelBody.add(row(addLayer));
        }
    }

    /**
     * Switches the Tree tab's view. This only changes what is shown, so the preset and tree stay as they are.
     *
     * @param simple Whether to show the Simple view rather than the Advanced one.
     */
    void showSimple(boolean simple) {
        simpleView = simple;
        viewChosen.accept(simple);
        rebuild();
    }

    /**
     * The Simple and Advanced choice at the top of the Tree tab.
     */
    private JPanel viewSwitch() {
        JRadioButton simple = new JRadioButton("Simple", simpleView);
        JRadioButton advanced = new JRadioButton("Advanced", !simpleView);
        simple.setToolTipText("A few whole-tree sliders");
        advanced.setToolTipText("Every setting for every branch level");
        ButtonGroup group = new ButtonGroup();
        group.add(simple);
        group.add(advanced);
        simple.addActionListener(event -> {
            if (!simpleView) {
                SwingUtilities.invokeLater(() -> showSimple(true));
            }
        });
        advanced.addActionListener(event -> {
            if (simpleView) {
                SwingUtilities.invokeLater(() -> showSimple(false));
            }
        });
        return row(new JLabel("View"), simple, advanced);
    }

    /**
     * Advanced uses every shape. Survival uses only logs, wood and leaves that will not decay. Conquest Reforged uses
     * that mod's tree blocks.
     */
    private JPanel modeSwitch() {
        ButtonGroup group = new ButtonGroup();
        return row(new JLabel("Mode"),
                modeButton(group, VoxelSettings.Mode.ADVANCED, "Advanced", "Uses every block shape, plants and fine detail"),
                modeButton(group, VoxelSettings.Mode.SURVIVAL, "Survival",
                        "Only logs, wood and leaves, with leaves kept within 6 blocks of a log"),
                modeButton(group, VoxelSettings.Mode.CONQUEST, "Conquest Reforged",
                        "The Conquest Reforged mod's logs, branches and leaves, for Minecraft 1.21.1"));
    }

    private JRadioButton modeButton(ButtonGroup group, VoxelSettings.Mode mode, String name, String tip) {
        JRadioButton button = new JRadioButton(name, document.preset().shapes().mode() == mode);
        button.setToolTipText(tip);
        group.add(button);
        button.addActionListener(event -> {
            if (document.preset().shapes().mode() == mode) {
                return;
            }
            structuralLater(() -> {
                if (mode == VoxelSettings.Mode.ADVANCED) {
                    document.clear("shapes.mode");
                } else {
                    document.setText("shapes.mode", mode.name().toLowerCase(Locale.ROOT));
                }
            });
        });
        return button;
    }

    /**
     * Gives the current tree's height divided by its size scale: how many blocks, before size scale, a relative crown
     * radius of 1 stands for.
     *
     * @param size Supplies the value, or 0 when there is no tree yet.
     */
    public void onTreeSize(DoubleSupplier size) {
        treeSize = size;
    }

    /**
     * Tells the viewer which leaf generators are being edited, one bit each, so it can show only those leaves.
     *
     * @param shown Receives the mask, or 0 for none.
     */
    public void onLeavesShown(IntConsumer shown) {
        leavesShown = shown;
    }


    /**
     * Tells the viewer which branch level to outline.
     *
     * @param shown Receives the level index, or -1 for none.
     */
    public void onLevelShown(IntConsumer shown) {
        levelShown = shown;
    }

    public void onProfileShown(Consumer<double[][]> shown) {
        profileShown = shown;
    }

    /**
     * What the viewer knows about the current tree. The catalog is null without assets, and the unknown blocks are
     * empty without assets.
     *
     * @param catalog       Blocks offered by the editor's pickers, or null without assets.
     * @param unknownBlocks Blocks with no usable model; empty without assets.
     * @param tints         Tints for the Biome tab's colors, or null without assets.
     */
    public record Context(BlockCatalog catalog, Set<String> unknownBlocks, TintColors tints) {
        public Context(BlockCatalog catalog, Set<String> unknownBlocks) {
            this(catalog, unknownBlocks, null);
        }
    }

    /**
     * A vertical list that fits the scroll pane's width.
     */
    static final class Body extends JPanel implements Scrollable {
        private int dropLine = -1;

        Body() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        }

        /**
         * Shows where a dragged section will land, or hides the line for -1.
         *
         * @param y Height of the line, or -1 to hide it.
         */
        void showDropLine(int y) {
            dropLine = y;
            repaint();
        }

        /**
         * Draws the line that shows where a dragged leaf section will land.
         *
         * @param graphics Where to draw.
         */
        @Override
        protected void paintChildren(Graphics graphics) {
            super.paintChildren(graphics);
            if (dropLine >= 0) {
                graphics.setColor(DROP_COLOR);
                graphics.fillRect(0, dropLine - 1, getWidth(), 3);
            }
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 18;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return visible.height - 18;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
