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

package com.jeffch.arbor.viewer;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import org.jspecify.annotations.Nullable;
import com.jeffch.arbor.viewer.render.ScreenshotRenderer;
import com.jeffch.arbor.viewer.ui.ControlPanel;
import com.jeffch.arbor.viewer.ui.ScenePanel;
import com.jeffch.arbor.viewer.ui.SettingsPanel;
import com.jeffch.arbor.viewer.ui.UiParts;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/**
 * How the editor window is laid out: one screen, with the 3D view between the controls and the settings, or split
 * screen, with the 3D view in a window of its own. Holds the View menu, the edge buttons that fold the side panes away,
 * and what the right pane shows. Runs on the Swing thread.
 */
final class ViewerLayout {
    private static final String SPLIT_SCREEN_KEY = "splitScreen";
    private static final String SHOWN_PAGES_KEY = "splitScreenPages";
    /**
     * The settings pane's starting width: enough for the Tree, Voxelizer, Decorators and Export tabs in one row.
     */
    private static final int SETTINGS_WIDTH = 540;
    private static final int SETTINGS_MIN_WIDTH = 180;

    private final JFrame frame;
    private final ViewPanel viewPanel;
    private final JScrollPane controls;
    private final JPanel settingsHolder;
    /**
     * The first page's edge button and View menu item in split screen, renamed for bushes; null on one screen.
     */
    private UiParts.@Nullable EdgeButton treeButton;
    private @Nullable JCheckBoxMenuItem treeItem;
    private final ViewerState state;
    private final ScenePanel scenePanel;
    private final Supplier<SettingsPanel> settings;
    private final Consumer<Boolean> blockOffsetsChanged;
    private final Runnable locateJar;
    private final Runnable locateConquestJar;
    private final Runnable statusChanged;
    /**
     * Settings pages shown side by side in split screen.
     */
    private final Set<String> shownPages = new HashSet<>();
    private JMenu viewMenu;
    /**
     * The 3D view's own window in split screen, or null.
     */
    private JFrame viewFrame;
    private boolean splitScreen;
    private RightPane rightPane = RightPane.SETTINGS;
    private ButtonModel environmentModel;

    /**
     * @param frame               The editor window.
     * @param panel               The controls.
     * @param viewPanel           The 3D view.
     * @param settingsHolder      Holds the settings panel.
     * @param state               The view settings, for the Block Offsets item.
     * @param scenePanel          The Scene panel, whose sample scene leaves when the Environment Preview does.
     * @param settings            The settings panel in the window now.
     * @param blockOffsetsChanged Told when plants are shifted off their block centre or put back.
     * @param locateJar           Asks for a Minecraft game jar.
     * @param locateConquestJar   Asks for a Conquest Reforged jar.
     * @param statusChanged       Refreshes the window titles.
     */
    ViewerLayout(JFrame frame, ControlPanel panel, ViewPanel viewPanel, JPanel settingsHolder, ViewerState state,
                 ScenePanel scenePanel, Supplier<SettingsPanel> settings, Consumer<Boolean> blockOffsetsChanged,
                 Runnable locateJar, Runnable locateConquestJar, Runnable statusChanged) {
        this.frame = frame;
        this.viewPanel = viewPanel;
        this.settingsHolder = settingsHolder;
        this.state = state;
        this.scenePanel = scenePanel;
        this.settings = settings;
        this.blockOffsetsChanged = blockOffsetsChanged;
        this.locateJar = locateJar;
        this.locateConquestJar = locateConquestJar;
        this.statusChanged = statusChanged;
        controls = new JScrollPane(panel, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        controls.getVerticalScrollBar().setUnitIncrement(18);
        controls.setBorder(null);
        // Dragging stops before the view mode buttons' names are cut short, leaving room for the scroll bar; the edge
        // button still folds the panel away completely.
        int controlsMin = panel.getMinimumSize().width + UIManager.getInt("ScrollBar.width");
        controls.setMinimumSize(new Dimension(controlsMin, 0));
        controls.setPreferredSize(new Dimension(Math.max(280, controlsMin), 300));
        settingsHolder.setPreferredSize(new Dimension(SETTINGS_WIDTH, ScreenshotRenderer.DEFAULT_HEIGHT));
        // Narrow enough for half a laptop screen; the tabs wrap and the rows inside wrap or shrink.
        settingsHolder.setMinimumSize(new Dimension(SETTINGS_MIN_WIDTH, 0));
        Preferences preferences = Preferences.userNodeForPackage(ViewerApp.class);
        String pages = preferences.get(SHOWN_PAGES_KEY, String.join(",", SettingsPanel.PAGES));
        shownPages.addAll(pages.isEmpty() ? List.of() : List.of(pages.split(",")));
    }

    /**
     * A View menu checkbox that shares its state with an edge button.
     *
     * @param text  Menu text.
     * @param model Shared state.
     * @param key   Key pressed with Ctrl to toggle it, or 0 for none.
     */
    private static JCheckBoxMenuItem menuToggle(String text, ButtonModel model, int key) {
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(text);
        item.setModel(model);
        if (key != 0) {
            item.setAccelerator(KeyStroke.getKeyStroke(key, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        }
        return item;
    }

    /**
     * A strip down one edge of the window holding tool window buttons, as in IntelliJ.
     *
     * @param left    Whether the strip is on the left edge.
     * @param buttons The buttons, top to bottom.
     */
    private static JComponent edgeStrip(boolean left, JComponent... buttons) {
        JPanel strip = new JPanel();
        strip.setLayout(new BoxLayout(strip, BoxLayout.Y_AXIS));
        strip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, left ? 0 : 1, 0, left ? 1 : 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(4, 2, 4, 2)));
        for (JComponent button : buttons) {
            button.setAlignmentX(Component.CENTER_ALIGNMENT);
            strip.add(button);
            strip.add(Box.createVerticalStrut(4));
        }
        return strip;
    }

    /**
     * Adds the View menu to the menu bar.
     *
     * @param menuBar The window's menu bar.
     */
    void addViewMenu(JMenuBar menuBar) {
        // Made here, after the theme, so it looks like the File menu.
        viewMenu = new JMenu("View");
        menuBar.add(viewMenu);
        viewMenu.setMnemonic(KeyEvent.VK_V);
    }

    /**
     * Shows the window, laid out as one screen or split screen, whichever was used last.
     */
    void show() {
        Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(1500, screen.width), Math.min(900, screen.height));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        // After the window is shown, so a split screen knows which screen the editor is on.
        layOut(Preferences.userNodeForPackage(ViewerApp.class).getBoolean(SPLIT_SCREEN_KEY, false));
    }

    /**
     * Names the 3D view's own window after the preset, in split screen.
     *
     * @param sourceName Name of the preset.
     */
    void titleViewWindow(String sourceName) {
        if (viewFrame != null) {
            viewFrame.setTitle(sourceName + " - 3D view - Arbor");
        }
    }

    /**
     * Lays the editor out as one screen, with the 3D view between the controls and the settings, or as split screen,
     * with the 3D view in a window of its own, on another screen when there is one, and the controls beside the Tree,
     * Voxelizer, Decorators and Export pages. The controls always show in split screen; the pages each have a button.
     *
     * @param split Whether to split the screen.
     */
    private void layOut(boolean split) {
        splitScreen = split;
        Preferences.userNodeForPackage(ViewerApp.class).putBoolean(SPLIT_SCREEN_KEY, split);
        Container content = frame.getContentPane();
        content.removeAll();
        viewMenu.removeAll();
        treeButton = null;
        treeItem = null;
        addViewOptions(split);
        if (split) {
            layOutSplit(content);
        } else {
            layOutSingle(content);
        }
        viewMenu.addSeparator();
        JMenuItem locate = new JMenuItem("Locate Minecraft Jar...");
        locate.addActionListener(event -> locateJar.run());
        viewMenu.add(locate);
        JMenuItem locateConquest = new JMenuItem("Locate Conquest Reforged Jar...");
        locateConquest.addActionListener(event -> locateConquestJar.run());
        viewMenu.add(locateConquest);
        content.revalidate();
        content.repaint();
    }

    /**
     * The View menu's screen choice and block offsets.
     */
    private void addViewOptions(boolean split) {
        ButtonGroup screens = new ButtonGroup();
        for (boolean splitItem : new boolean[]{false, true}) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(splitItem ? "Split Screen" : "Single Screen",
                    splitItem == split);
            item.setToolTipText(splitItem ? "The 3D view in its own window, and every settings page side by side"
                    : "The 3D view and the settings in this window");
            item.addActionListener(event -> {
                if (splitScreen != splitItem) {
                    layOut(splitItem);
                }
            });
            screens.add(item);
            viewMenu.add(item);
        }
        viewMenu.addSeparator();
        JCheckBoxMenuItem offsets = new JCheckBoxMenuItem("Block Offsets", state.blockOffsets);
        offsets.setToolTipText("Shift plants a little off their block centre, by block position, as Minecraft does");
        offsets.addActionListener(event -> {
            boolean on = offsets.isSelected();
            state.blockOffsets = on;
            blockOffsetsChanged.accept(on);
        });
        viewMenu.add(offsets);
        viewMenu.addSeparator();
    }

    /**
     * The controls beside every settings page, with the 3D view in a window of its own.
     */
    private void layOutSplit(Container content) {
        List<JComponent> buttons = new ArrayList<>();
        // The Environment Preview is a pane of its own: it takes the pages' place rather than sitting beside them.
        environmentModel = new JToggleButton.ToggleButtonModel();
        environmentModel.setSelected(rightPane == RightPane.ENVIRONMENT);
        environmentModel.addItemListener(event -> {
            rightPane = environmentModel.isSelected() ? RightPane.ENVIRONMENT : RightPane.SETTINGS;
            fillRightPane();
        });
        for (String page : SettingsPanel.PAGES) {
            if (page.equals("Environment")) {
                buttons.add(new UiParts.EdgeButton(SettingsPanel.ENVIRONMENT_PREVIEW,
                        new FlatSVGIcon("icons/page-environment.svg"), true, environmentModel));
                viewMenu.add(menuToggle("Show " + SettingsPanel.ENVIRONMENT_PREVIEW, environmentModel, 0));
                continue;
            }
            ButtonModel shown = new JToggleButton.ToggleButtonModel();
            shown.setSelected(shownPages.contains(page));
            shown.addItemListener(event -> showPage(page, shown.isSelected()));
            UiParts.EdgeButton button = new UiParts.EdgeButton(page, new FlatSVGIcon("icons/page-"
                    + page.toLowerCase(Locale.ROOT) + ".svg"), true, shown);
            JCheckBoxMenuItem item = menuToggle("Show " + page, shown, 0);
            if (page.equals("Tree")) {
                treeButton = button;
                treeItem = item;
            }
            buttons.add(button);
            viewMenu.add(item);
        }
        content.add(controls, BorderLayout.WEST);
        content.add(settingsHolder, BorderLayout.CENTER);
        content.add(edgeStrip(false, buttons.toArray(JComponent[]::new)), BorderLayout.EAST);
        fillRightPane();
        openViewWindow();
    }

    /**
     * The 3D view between the controls and one settings pane, all in this window.
     */
    private void layOutSingle(Container content) {
        closeViewWindow();
        JSplitPane inner = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, controls, viewPanel);
        inner.setResizeWeight(0);
        JSplitPane outer = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, inner, settingsHolder);
        outer.setResizeWeight(1);
        // Each side panel folds away with a button on its window edge, as tool windows do in IntelliJ, so a narrow
        // window can still show the tree.
        ButtonModel showControls = UiParts.sideModel(inner, true, controls.getPreferredSize().width);
        // The right pane holds the settings, Export or the Environment Preview, one at a time, as tool windows sharing an edge do in IntelliJ:
        // a button opens its pane in place of the other, and clicking the lit one closes the pane.
        ButtonModel rightOpen = UiParts.sideModel(outer, false, SETTINGS_WIDTH);
        ButtonModel showSettings = new JToggleButton.ToggleButtonModel();
        ButtonModel showExport = new JToggleButton.ToggleButtonModel();
        ButtonModel showEnvironment = new JToggleButton.ToggleButtonModel();
        Runnable lightUp = () -> {
            showSettings.setSelected(rightOpen.isSelected() && rightPane == RightPane.SETTINGS);
            showExport.setSelected(rightOpen.isSelected() && rightPane == RightPane.EXPORT);
            showEnvironment.setSelected(rightOpen.isSelected() && rightPane == RightPane.ENVIRONMENT);
        };
        rightOpen.addItemListener(event -> lightUp.run());
        showSettings.addActionListener(
                event -> showRight(rightOpen, RightPane.SETTINGS, showSettings.isSelected(), lightUp));
        showExport.addActionListener(event -> showRight(rightOpen, RightPane.EXPORT, showExport.isSelected(), lightUp));
        showEnvironment.addActionListener(
                event -> showRight(rightOpen, RightPane.ENVIRONMENT, showEnvironment.isSelected(), lightUp));
        lightUp.run();
        viewMenu.add(menuToggle("Show Controls", showControls, KeyEvent.VK_OPEN_BRACKET));
        viewMenu.add(menuToggle("Show Settings", showSettings, KeyEvent.VK_CLOSE_BRACKET));
        viewMenu.add(menuToggle("Show Export", showExport, 0));
        viewMenu.add(menuToggle("Show " + SettingsPanel.ENVIRONMENT_PREVIEW, showEnvironment, 0));
        content.add(edgeStrip(true, new UiParts.EdgeButton("Controls", new FlatSVGIcon("icons/controls.svg"), false,
                showControls)), BorderLayout.WEST);
        content.add(outer, BorderLayout.CENTER);
        content.add(edgeStrip(false,
                        new UiParts.EdgeButton("Settings", new FlatSVGIcon("icons/settings.svg"), true, showSettings),
                        new UiParts.EdgeButton("Export", new FlatSVGIcon("icons/page-export.svg"), true, showExport),
                        new UiParts.EdgeButton(SettingsPanel.ENVIRONMENT_PREVIEW, new FlatSVGIcon("icons/page-environment.svg"),
                                true, showEnvironment)),
                BorderLayout.EAST);
        fillRightPane();
        SwingUtilities.invokeLater(() -> {
            // Once laid out: the settings get their starting width and the controls column keeps its own, and the view
            // takes the rest. Left to the split panes, the settings got only what was left over.
            outer.setDividerLocation(Math.max(outer.getWidth() / 2,
                    outer.getWidth() - outer.getDividerSize() - SETTINGS_WIDTH));
            inner.setDividerLocation(controls.getPreferredSize().width);
            controls.getViewport().setViewPosition(new java.awt.Point(0, 0));
        });
    }

    /**
     * Puts whatever the right pane is on into the settings panel. Showing anything but the Environment Preview takes a
     * sample scene down, back to the single tree.
     */
    void fillRightPane() {
        SettingsPanel settingsPanel = settings.get();
        if (treeButton != null) {
            String label = settingsPanel.label("Tree");
            treeButton.setText(label);
            treeItem.setText("Show " + label);
        }
        if (rightPane == RightPane.ENVIRONMENT) {
            settingsPanel.showEnvironmentPreview();
            return;
        }
        scenePanel.leave();
        if (splitScreen) {
            settingsPanel.showPages(shownPages);
        } else if (rightPane == RightPane.EXPORT) {
            settingsPanel.showExport();
        } else {
            settingsPanel.showPages(null);
        }
    }

    /**
     * On one screen: opens the right pane on the settings, Export or the Environment Preview, or closes it.
     *
     * @param rightOpen Whether the right pane is open.
     * @param pane      What to show.
     * @param open      Whether to open it on that, or else close the pane.
     * @param lightUp   Lights the edge button of whatever shows.
     */
    private void showRight(ButtonModel rightOpen, RightPane pane, boolean open, Runnable lightUp) {
        if (open) {
            rightPane = pane;
            fillRightPane();
        }
        rightOpen.setSelected(open);
        lightUp.run();
    }

    /**
     * Shows or hides one settings page in split screen, and remembers the choice.
     *
     * @param page Page name.
     * @param show Whether to show it.
     */
    private void showPage(String page, boolean show) {
        if (show) {
            shownPages.add(page);
        } else {
            shownPages.remove(page);
        }
        Preferences.userNodeForPackage(ViewerApp.class).put(SHOWN_PAGES_KEY, String.join(",", shownPages));
        // Choosing a page leaves the Environment Preview, which fills the pane again.
        if (environmentModel != null && environmentModel.isSelected()) {
            environmentModel.setSelected(false);
        } else {
            fillRightPane();
        }
    }

    /**
     * Gives the 3D view a window of its own: filling another screen when there is one, otherwise the right half of
     * this one. Closing it goes back to one screen.
     */
    private void openViewWindow() {
        viewFrame = new JFrame();
        viewFrame.setIconImages(frame.getIconImages());
        viewFrame.add(viewPanel, BorderLayout.CENTER);
        viewFrame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        viewFrame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                layOut(false);
            }
        });
        GraphicsDevice editorScreen = frame.getGraphicsConfiguration().getDevice();
        GraphicsConfiguration target = frame.getGraphicsConfiguration();
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            if (device != editorScreen) {
                target = device.getDefaultConfiguration();
                break;
            }
        }
        Rectangle bounds = target.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(target);
        Rectangle usable = new Rectangle(bounds.x + insets.left, bounds.y + insets.top,
                bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom);
        boolean ownScreen = target.getDevice() != editorScreen;
        if (!ownScreen) {
            usable.x += usable.width / 2;
            usable.width -= usable.width / 2;
        }
        viewFrame.setBounds(usable);
        statusChanged.run();
        viewFrame.setVisible(true);
        if (ownScreen) {
            viewFrame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        }
    }

    private void closeViewWindow() {
        if (viewFrame == null) {
            return;
        }
        viewFrame.getContentPane().remove(viewPanel);
        viewFrame.dispose();
        viewFrame = null;
    }

    /**
     * On one screen, what the right pane holds; in split screen, whether the Environment Preview replaces the pages.
     */
    private enum RightPane {SETTINGS, EXPORT, ENVIRONMENT}
}
