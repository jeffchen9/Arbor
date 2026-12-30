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

import com.jeffch.arbor.export.BatchExporter;
import com.jeffch.arbor.export.ExportFormat;
import com.jeffch.arbor.export.SchemWriter;
import com.jeffch.arbor.preset.Environment;
import com.jeffch.arbor.preset.PresetDocument;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Batch export from the editor, as .schem, .litematic or .nbt files. It uses the current settings, including unsaved
 * edits, and random seeds. Trees always grow on flat ground; the Environment Preview's wind and sun can be baked in, its
 * slope never is.
 */
final class ExportControls extends JPanel implements AutoCloseable {
    static final String ROOT_DEPTH_TIP = "Blocks of trunk added below the paste point so the tree can sink into uneven "
            + "ground";
    private static final int MAX_COUNT = 100_000;
    private static final int PROGRESS_MILLIS = 150;
    private final PresetDocument document;
    private final JSpinner count = new JSpinner(new SpinnerNumberModel(10, 1, MAX_COUNT, 5));
    private final JSpinner rootDepth = new JSpinner(new SpinnerNumberModel(0, 0, BatchExporter.MAX_ROOT_DEPTH, 1));
    private final JTextField folder = new JTextField();
    private final JTextField name = new JTextField();
    private final JComboBox<ExportFormat> format = new JComboBox<>(ExportFormat.values());
    private final JCheckBox useEnvironment = new JCheckBox("Use the Environment Preview's wind and sun", true);
    private final JTextArea environmentNote = UiParts.textBlock(UiParts.MUTED);
    private final JTextArea formatNote = UiParts.textBlock(UiParts.WARNING);
    private final JButton browse = new JButton("Browse...");
    private final JButton export = new JButton("Export");
    private final JButton cancel = new JButton("Cancel");
    private final JProgressBar progress = new JProgressBar();
    private final JTextArea result = UiParts.textBlock(null);
    private final Timer timer = new Timer(PROGRESS_MILLIS, event -> refresh());
    private Supplier<Environment> environment = () -> Environment.NONE;
    private boolean filling;
    private boolean customFolder;
    private boolean customName;
    private volatile boolean cancelled;
    private volatile int finished;
    private volatile int total;
    private volatile String message = "";
    private Thread thread;

    /**
     * Builds the folder, file name, count, format and root depth fields with the export and cancel buttons. The
     * folder and name follow the preset until the user types in them.
     *
     * @param document Preset being edited.
     */
    ExportControls(PresetDocument document) {
        this.document = document;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JPanel target = new JPanel(new GridBagLayout());
        JPanel folderRow = new JPanel(new BorderLayout(4, 0));
        folderRow.add(folder, BorderLayout.CENTER);
        folderRow.add(browse, BorderLayout.EAST);
        addRow(target, 0, "Folder", folderRow);
        addRow(target, 1, "File name", name);
        addRow(target, 2, "Number of trees", count);
        addRow(target, 3, "Format", format);
        JLabel depthLabel = addRow(target, 4, "Root depth", rootDepth);
        depthLabel.setToolTipText(ROOT_DEPTH_TIP);
        rootDepth.setToolTipText(ROOT_DEPTH_TIP);
        target.setMaximumSize(new Dimension(Integer.MAX_VALUE, target.getPreferredSize().height));
        JPanel controls = buttons(export, cancel);
        for (JComponent part : new JComponent[]{target, useEnvironment, held(environmentNote), held(formatNote), controls,
                progress, result}) {
            part.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(part);
        }
        add(Box.createVerticalGlue());
        progress.setStringPainted(true);
        progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, progress.getPreferredSize().height));
        for (JTextArea text : new JTextArea[]{result, formatNote, environmentNote}) {
            text.setFocusable(false);
        }
        formatNote.setText(ExportFormat.NBT_LIMIT);
        format.addActionListener(event -> refresh());
        useEnvironment.addActionListener(event -> refresh());
        onTyped(folder, () -> customFolder = true);
        onTyped(name, () -> customName = true);
        browse.addActionListener(event -> chooseFolder());
        export.addActionListener(event -> startExport());
        cancel.addActionListener(event -> cancelled = true);
        refresh();
    }

    /**
     * A labeled field in the form's grid.
     *
     * @param panel Form panel.
     * @param row   Grid row.
     * @param label Label text.
     * @param field Field to add.
     * @return The label.
     */
    private static JLabel addRow(JPanel panel, int row, String label, JComponent field) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.insets = new Insets(2, 0, 2, 6);
        constraints.anchor = GridBagConstraints.WEST;
        JLabel shown = new JLabel(label);
        panel.add(shown, constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(2, 0, 2, 0);
        panel.add(field, constraints);
        return shown;
    }

    /**
     * Buttons in a row, held to their height.
     *
     * @param buttons Buttons, left to right.
     */
    private static JPanel buttons(JButton... buttons) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
        for (JButton button : buttons) {
            if (row.getComponentCount() > 0) {
                row.add(Box.createHorizontalStrut(4));
            }
            row.add(button);
        }
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    /**
     * Wrapping text held to the height it needs, so it does not take the pane's spare height and push the buttons down.
     *
     * @param text Text to hold.
     */
    private static JPanel held(JTextArea text) {
        JPanel holder = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        holder.add(text);
        return holder;
    }

    /**
     * Sets a field's text only when it differs, so the cursor does not jump.
     *
     * @param field Field to update.
     * @param text  New text.
     */
    private static void setIfChanged(JTextField field, String text) {
        if (!field.getText().equals(text)) {
            field.setText(text);
        }
    }

    /**
     * What wind and sun will be baked into the files, or empty when neither is changed.
     *
     * @param baked As from {@link #exportEnvironment()}.
     */
    static String summary(Environment baked) {
        Environment.Wind wind = baked.wind();
        List<String> parts = new ArrayList<>();
        if (wind != null) {
            parts.add(String.format("Wind %.3f toward %.0f° (%s), gust %.2f", wind.strength(), wind.degrees(),
                    EnvironmentPanel.heading(wind.degrees()), wind.gust()));
        }
        if (baked.sunPull() != 1) {
            parts.add(String.format("sun %.2f", baked.sunPull()));
        }
        return String.join(", ", parts);
    }

    /**
     * Bakes this environment's wind and sun into exported trees while the box is ticked. Its ground is never used.
     *
     * @param environment The Environment tab's current environment.
     */
    void useEnvironment(Supplier<Environment> environment) {
        this.environment = environment;
        refresh();
    }

    /**
     * Runs {@code typed} when the user edits the field, but not when the program fills it in.
     *
     * @param field Field to watch.
     * @param typed Runs after a user edit.
     */
    private void onTyped(JTextField field, Runnable typed) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            private void changed() {
                if (!filling) {
                    typed.run();
                    refresh();
                }
            }

            @Override
            public void insertUpdate(DocumentEvent event) {
                changed();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                changed();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                changed();
            }
        });
    }

    /**
     * Picks a folder with a dialog that opens at the typed one.
     */
    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser(BatchExporter.browseStart(folder.getText()).toFile());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Export Folder");
        if (chooser.showDialog(this, "Select") == JFileChooser.APPROVE_OPTION) {
            folder.setText(chooser.getSelectedFile().getPath());
        }
    }

    /**
     * Whether an export is in progress.
     */
    boolean running() {
        return thread != null && thread.isAlive();
    }

    /**
     * The wind and sun exported trees grow in: the Environment tab's while the box is ticked, otherwise the design's
     * own. The ground is always left out, since exported trees grow on flat ground.
     */
    Environment exportEnvironment() {
        if (!useEnvironment.isSelected()) {
            return Environment.NONE;
        }
        Environment shown = environment.get();
        return new Environment(shown.wind(), shown.sunPull(), null);
    }

    /**
     * Updates the buttons, target, summary and progress. The target follows the preset until the user edits it.
     */
    void refresh() {
        boolean running = thread != null && thread.isAlive();
        filling = true;
        if (!customFolder) {
            setIfChanged(folder, BatchExporter.defaultFolder(document.preset()).toString());
        }
        if (!customName) {
            setIfChanged(name, BatchExporter.defaultName(document.preset()));
        }
        filling = false;
        String problem = BatchExporter.safeFileName(name.getText()).isEmpty() ? "Enter a file name."
                : folderProblem().or(document.preset()::unpicked).orElse(null);
        boolean valid = !running && document.error() == null;
        export.setEnabled(valid && problem == null);
        for (JComponent field : new JComponent[]{count, folder, name, browse, format, rootDepth, useEnvironment}) {
            field.setEnabled(!running);
        }
        environmentNote.setText(summary(exportEnvironment()));
        environmentNote.setVisible(!environmentNote.getText().isEmpty());
        formatNote.setVisible(format.getSelectedItem() == ExportFormat.NBT);
        cancel.setEnabled(running);
        progress.setVisible(running);
        progress.setMaximum(Math.max(1, total));
        progress.setValue(finished);
        progress.setString(finished + " of " + total + " trees");
        result.setText(problem != null ? problem : message);
        if (!running) {
            timer.stop();
        }
    }

    /**
     * Why the typed folder cannot be used, or empty when it can.
     */
    private Optional<String> folderProblem() {
        if (folder.getText().isBlank()) {
            return Optional.of("Choose a folder.");
        }
        try {
            Path.of(folder.getText().trim());
            return Optional.empty();
        } catch (InvalidPathException e) {
            return Optional.of("That folder path is not valid.");
        }
    }

    /**
     * Exports the number of trees asked for, under the typed name.
     */
    private void startExport() {
        var preset = document.preset();
        int trees = (Integer) count.getValue();
        Path target = Path.of(folder.getText().trim());
        String fileName = name.getText();
        ExportFormat chosen = (ExportFormat) format.getSelectedItem();
        Environment baked = exportEnvironment();
        int depth = (Integer) rootDepth.getValue();
        start(trees, target, "", (done, stop) -> BatchExporter.export(preset, trees, target, fileName,
                SchemWriter.DEFAULT_DATA_VERSION, chosen, baked, depth, done, stop));
    }

    /**
     * Starts an export on a background thread, showing progress as trees finish. Everything the job uses is read before
     * it starts, so the thread never touches the editor.
     *
     * @param trees  Number of trees the job writes.
     * @param target Folder it writes into.
     * @param extra  Added after the tree count in the result, such as " and a manifest".
     * @param job    The export.
     */
    private void start(int trees, Path target, String extra, Job job) {
        cancelled = false;
        finished = 0;
        total = trees;
        message = "";
        thread = new Thread(() -> {
            try {
                int written = job.run(done -> finished = Math.max(finished, done), () -> cancelled);
                message = (cancelled ? "Cancelled after " + written + " trees" : "Wrote " + written + " trees" + extra)
                        + " to " + target.toAbsolutePath();
            } catch (Exception | OutOfMemoryError e) {
                message = "Export failed: " + e.getMessage();
            }
        }, "schematic-export");
        thread.setDaemon(true);
        thread.start();
        timer.start();
        refresh();
    }

    /**
     * Stops after the trees in progress, so closing the viewer never leaves a half-written file.
     */
    @Override
    public void close() throws InterruptedException {
        cancelled = true;
        if (thread != null) {
            thread.join();
        }
    }

    /**
     * One export run on the background thread.
     */
    private interface Job {
        /**
         * Writes the files and returns how many trees were written.
         *
         * @param progress  Receives the number of trees finished so far.
         * @param cancelled Checked before each tree.
         */
        int run(IntConsumer progress, BooleanSupplier cancelled) throws IOException;
    }
}
