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

import com.jeffch.arbor.scene.SceneSettings;
import com.jeffch.arbor.viewer.ViewerState;

import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The Forest scene section of the Environment tab: many trees of the design on a patch of hilly ground, with the
 * slope, wind and sun pull of the environment settings above it. A scene is slow to grow, so it is built only when
 * View scene is pressed; later changes only show a hint until the next press.
 */
public final class ScenePanel extends JPanel {
    static final String TITLE = "Sample scene";
    static final String HINT = "Settings changed since this view.";
    private static final long RANDOM_SEED_LIMIT = 1_000_000;
    private static final Map<String, String> TIPS = Map.of(
            "--scene-density", "Trees per 1000 blocks of ground. At most " + SceneSettings.MAX_TREES
                    + " trees are planted.",
            "--scene-roughness", "Height in blocks of the hills laid over the slope. 0 is a smooth plane.",
            "--scene-shyness", "How far neighbouring crowns keep apart. 0 lets them overlap.",
            "--scene-shade", "How strongly shade from neighbours thins leaves and branches. 0 is no shade.",
            "--scene-sun-heading", "The way toward the sun, seen from above: 0 toward +x, 90 toward +z. Sets where "
                    + "shade falls.",
            "--scene-sun-height", "Angle of the sun above the horizon. A low sun casts longer shade.");
    private final ViewerState state;
    private final Actions actions;
    private final Map<ViewerState.Setting, JSlider> sliders = new LinkedHashMap<>();
    private final JTextField seedField = new JTextField(10);
    private final JButton view = new JButton("View scene");
    private final JButton cancel = new JButton("Cancel");
    private final JProgressBar progress = new JProgressBar();
    private final JLabel status = new JLabel(" ");
    private final JLabel hint = new JLabel(HINT);
    private final Timer clock = new Timer(200, event -> showProgress());
    private boolean building;
    private boolean shown;
    private boolean changed;
    private long started;
    private int estimate;
    private int finished;

    /**
     * @param state   Viewer state holding the scene and environment settings.
     * @param actions What the buttons do.
     */
    public ScenePanel(ViewerState state, Actions actions) {
        this.state = state;
        this.actions = actions;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JLabel title = new JLabel(TITLE);
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setBorder(BorderFactory.createEmptyBorder(6, 6, 2, 6));
        add(UiParts.row(title));
        for (ViewerState.Setting setting : ViewerState.SCENE) {
            EnvironmentPanel.SliderRow row = EnvironmentPanel.sliderRow(state, setting, TIPS.get(setting.option()),
                    () -> false, this::settingsChanged);
            sliders.put(setting, row.slider());
            add(row.row());
        }
        add(seedRow());
        view.setToolTipText("Grow the scene with the settings now shown");
        cancel.setToolTipText("Stop building the scene");
        view.addActionListener(event -> startView());
        cancel.addActionListener(event -> {
            actions.cancel();
            cancelled();
        });
        add(UiParts.row(view, cancel));
        progress.setStringPainted(true);
        progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, progress.getPreferredSize().height));
        progress.setAlignmentX(LEFT_ALIGNMENT);
        add(progress);
        add(UiParts.row(status));
        hint.setForeground(UiParts.WARNING);
        add(UiParts.row(hint));
        update();
    }

    /**
     * About how many trees a scene plants: its density over its ground, at most {@link SceneSettings#MAX_TREES}.
     *
     * @param settings Scene settings.
     */
    static int estimate(SceneSettings settings) {
        double trees = settings.treeDensity() * settings.size() * settings.size() / 1000;
        return (int) Math.min(SceneSettings.MAX_TREES, Math.round(trees));
    }

    /**
     * A finished scene in one line, such as "212 trees, 3.4 s".
     *
     * @param trees How many trees it has.
     * @param nanos How long it took, in nanoseconds.
     */
    static String summary(int trees, long nanos) {
        return String.format("%d %s, %.1f s", trees, trees == 1 ? "tree" : "trees", nanos / 1e9);
    }

    /**
     * The Environment tab's page: the environment settings, then the Forest scene below a line, scrolling when the tab
     * is too short for both.
     *
     * @param environment The environment settings.
     * @param scene       The Forest scene section.
     */
    public static JComponent page(EnvironmentPanel environment, ScenePanel scene) {
        Column column = new Column();
        environment.setAlignmentX(LEFT_ALIGNMENT);
        scene.setAlignmentX(LEFT_ALIGNMENT);
        column.add(environment);
        column.add(UiParts.separator());
        column.add(scene);
        JScrollPane scroll = new JScrollPane(column, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        scroll.setBorder(null);
        return scroll;
    }

    /**
     * The seed field and a button for a random seed.
     */
    private JComponent seedRow() {
        seedField.setText(Long.toString(state.sceneSeed));
        seedField.setMaximumSize(seedField.getPreferredSize());
        seedField.addActionListener(event -> commitSeedText());
        seedField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent event) {
                commitSeedText();
            }
        });
        JButton random = new JButton("Random");
        random.setToolTipText("A new random scene seed");
        random.addActionListener(event -> setSeed(ThreadLocalRandom.current().nextLong(RANDOM_SEED_LIMIT)));
        JLabel name = new JLabel("Scene seed");
        String tip = "Seed of the terrain, the tree positions and every tree";
        name.setToolTipText(tip);
        seedField.setToolTipText(tip);
        return UiParts.row(name, seedField, random);
    }

    /**
     * Uses the typed seed, or restores the current one when the text is not a whole number.
     */
    private void commitSeedText() {
        try {
            long typed = Long.parseLong(seedField.getText().trim());
            if (typed != state.sceneSeed) {
                setSeed(typed);
            }
        } catch (NumberFormatException e) {
            seedField.setText(Long.toString(state.sceneSeed));
        }
    }

    /**
     * Shows and keeps a new scene seed.
     *
     * @param seed The seed.
     */
    private void setSeed(long seed) {
        state.sceneSeed = seed;
        seedField.setText(Long.toString(seed));
        settingsChanged();
    }

    /**
     * Reads the settings and asks for a scene, as View scene does.
     */
    public void startView() {
        if (building) {
            return;
        }
        commitSeedText();
        SceneSettings settings = state.sceneSettings();
        building = true;
        changed = false;
        finished = 0;
        estimate = estimate(settings);
        started = System.nanoTime();
        clock.start();
        showProgress();
        update();
        actions.view(settings);
    }

    /**
     * Goes back to the single tree: stops a scene being built and takes down one on show. Called when the Tree Settings
     * tab is shown again, and when the editor switches to another design. Does nothing when no scene is wanted.
     */
    public void leave() {
        if (!shown && !building) {
            return;
        }
        if (building) {
            actions.cancel();
        }
        building = false;
        shown = false;
        clock.stop();
        status.setForeground(null);
        status.setText(" ");
        update();
        actions.back();
    }

    /**
     * Notes that something the scene is grown from changed, so a scene on show no longer matches the settings.
     */
    public void settingsChanged() {
        changed = true;
        update();
    }

    /**
     * Shows how many trees of the scene being built are done.
     *
     * @param trees Trees finished so far.
     */
    public void progress(int trees) {
        finished = trees;
        showProgress();
    }

    /**
     * The scene being built is on show.
     *
     * @param trees How many trees it has.
     * @param nanos How long it took, in nanoseconds.
     */
    public void finished(int trees, long nanos) {
        building = false;
        shown = true;
        clock.stop();
        status.setForeground(null);
        status.setText(summary(trees, nanos));
        update();
    }

    /**
     * The scene being built was stopped; any scene on show stays.
     */
    void cancelled() {
        if (!building) {
            return;
        }
        building = false;
        // The settings shown were read for the scene that was stopped, not the one on show.
        changed = true;
        clock.stop();
        status.setForeground(null);
        status.setText("Cancelled");
        update();
    }

    /**
     * The scene being built could not be made; any scene on show stays.
     *
     * @param message Why.
     */
    public void failed(String message) {
        building = false;
        changed = true;
        clock.stop();
        status.setForeground(UiParts.ERROR);
        status.setText(message);
        update();
    }

    /**
     * Whether a scene is being built.
     */
    boolean building() {
        return building;
    }

    /**
     * Whether a scene is on show.
     */
    boolean showing() {
        return shown;
    }

    /**
     * Updates the progress bar's count and time.
     */
    private void showProgress() {
        if (!building) {
            return;
        }
        double seconds = (System.nanoTime() - started) / 1e9;
        boolean counted = estimate > 0 && finished <= estimate;
        progress.setIndeterminate(!counted);
        progress.setMaximum(Math.max(1, estimate));
        progress.setValue(Math.min(finished, estimate));
        progress.setString(String.format(counted ? "%1$d of about %2$d trees, %3$.1f s" : "%1$d trees, %3$.1f s",
                finished, estimate, seconds));
    }

    /**
     * Enables the buttons that apply now, and shows the progress and hint only when they mean something.
     */
    private void update() {
        view.setEnabled(!building);
        cancel.setEnabled(building);
        progress.setVisible(building);
        hint.setVisible(shown && changed);
    }

    /**
     * What the buttons ask for. All are called on the Swing thread.
     */
    public interface Actions {
        /**
         * Builds a scene and shows it when done.
         *
         * @param settings The scene settings, read when View scene was pressed.
         */
        void view(SceneSettings settings);

        /**
         * Stops the scene being built.
         */
        void cancel();

        /**
         * Shows the single tree again.
         */
        void back();
    }

    /**
     * A top-to-bottom column as wide as the scroll pane showing it, so its text wraps instead of scrolling sideways.
     */
    private static final class Column extends JPanel implements Scrollable {
        /**
         * An empty column.
         */
        Column() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }

        /**
         * Its own preferred size.
         */
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        /**
         * One mouse wheel step, as on the settings pages.
         */
        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 18;
        }

        /**
         * One page: the height shown.
         */
        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return visible.height;
        }

        /**
         * Always as wide as the scroll pane, so text wraps.
         */
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        /**
         * As tall as its contents, so it scrolls.
         */
        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
