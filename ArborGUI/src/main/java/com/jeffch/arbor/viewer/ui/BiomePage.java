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

import com.jeffch.arbor.viewer.minecraft.Biomes;
import com.jeffch.arbor.viewer.minecraft.TintColors;
import org.jspecify.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Consumer;

/**
 * The Biome tab: pick the biome a tree's crown is set to from a list, or by dragging a point over the game's own color
 * map, where it lands on the nearest biome when released. Biomes whose colors the map cannot give, such as swamp, are
 * chips under it. Every biome is drawn with its grass color on the left half and its foliage color on the right.
 */
final class BiomePage extends JPanel {
    private static final String NONE = "None";
    private static final int CHIP_GAP = 4;
    private final TintColors tints;
    private final Consumer<String> chosen;
    private @Nullable String current;
    private boolean foliageMap = true;

    /**
     * @param tints   Tints to draw with; plains' where the game's color maps are not found.
     * @param current The design's biome, or null for none.
     * @param chosen  Told the biome picked, or null for none.
     */
    BiomePage(TintColors tints, @Nullable String current, Consumer<String> chosen) {
        super(new BorderLayout(0, 6));
        this.tints = tints;
        this.current = Biomes.normalize(current);
        this.chosen = chosen;
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JComboBox<String> box = new JComboBox<>();
        box.setEditable(true);
        box.addItem(NONE);
        Biomes.names().forEach(box::addItem);
        box.setSelectedItem(current == null ? NONE : current);
        box.addActionListener(event -> {
            String typed = String.valueOf(box.getSelectedItem()).trim();
            String shown = this.current == null ? NONE : this.current;
            if (typed.equals(shown)) {
                return;
            }
            if (typed.equals(NONE)) {
                chosen.accept(null);
            } else if (typed.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) {
                chosen.accept(Biomes.normalize(typed));
            } else {
                box.setSelectedItem(shown);
            }
        });
        JToggleButton foliage = new JToggleButton("Foliage map", foliageMap);
        JToggleButton grass = new JToggleButton("Grass map", !foliageMap);
        ButtonGroup group = new ButtonGroup();
        group.add(foliage);
        group.add(grass);
        Map map = new Map();
        foliage.addActionListener(event -> {
            foliageMap = true;
            map.repaint();
        });
        grass.addActionListener(event -> {
            foliageMap = false;
            map.repaint();
        });
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.add(box, BorderLayout.CENTER);
        JPanel toggles = new JPanel(new GridLayout(1, 2, 2, 0));
        toggles.add(foliage);
        toggles.add(grass);
        top.add(toggles, BorderLayout.EAST);
        JPanel north = new JPanel(new BorderLayout(0, 6));
        north.add(top, BorderLayout.NORTH);
        JLabel note = new JLabel("<html>Drag the point; it snaps to the nearest biome on release. Left half of each dot is "
                + "grass, right half foliage. A tree with no biome keeps the world's own, and previews as plains.</html>");
        note.setForeground(UiParts.MUTED);
        north.add(note, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);
        add(map, BorderLayout.CENTER);
        add(new Chips(), BorderLayout.SOUTH);
    }

    private static Color color(float[] rgb) {
        return new Color(rgb[0], rgb[1], rgb[2]);
    }

    private static String shortName(String biome) {
        return biome.substring(biome.indexOf(':') + 1).replace('_', ' ');
    }

    private Color grass(String biome) {
        return color(tints.forBiome(biome).color("short_grass", 0));
    }

    private Color foliage(String biome) {
        return color(tints.forBiome(biome).color("oak_leaves", 0));
    }

    /**
     * Paints a dot or chip: grass on the left half, foliage on the right.
     */
    private void swatch(Graphics2D g, String biome, int x, int y, int w, int h, boolean oval, boolean selected) {
        Shape shape = oval ? new java.awt.geom.Ellipse2D.Double(x, y, w, h) : new Rectangle(x, y, w, h);
        Shape old = g.getClip();
        g.clip(shape);
        g.setColor(grass(biome));
        g.fillRect(x, y, w / 2, h);
        g.setColor(foliage(biome));
        g.fillRect(x + w / 2, y, w - w / 2, h);
        g.setClip(old);
        g.setColor(selected ? Color.WHITE : new Color(0, 0, 0, 170));
        g.setStroke(new BasicStroke(selected ? 2.5f : 1f));
        g.draw(shape);
        if (selected) {
            g.setColor(Color.BLACK);
            g.setStroke(new BasicStroke(1f));
            g.draw(oval ? new java.awt.geom.Ellipse2D.Double(x - 2, y - 2, w + 4, h + 4)
                    : new Rectangle(x - 2, y - 2, w + 4, h + 4));
        }
    }

    /**
     * The color map with the biomes on it.
     */
    private final class Map extends JComponent {
        private static final int DOT = 14;
        private static final int MARGIN = 14;
        private double[] drag;

        Map() {
            setPreferredSize(new Dimension(260, 260));
            setMinimumSize(new Dimension(160, 160));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    moved(event);
                }

                @Override
                public void mouseDragged(MouseEvent event) {
                    moved(event);
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    if (drag == null) {
                        return;
                    }
                    String nearest = Biomes.nearest(drag[0], drag[1]);
                    drag = null;
                    repaint();
                    if (!nearest.equals(current)) {
                        chosen.accept(nearest);
                    }
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            setToolTipText("Drag to choose a biome by its colors");
        }

        private int side() {
            return Math.max(40, Math.min(getWidth(), getHeight()) - 2 * MARGIN);
        }

        private void moved(MouseEvent event) {
            int side = side();
            double x = Math.clamp((event.getX() - MARGIN) / (double) side, 0, 1);
            double y = Math.clamp((event.getY() - MARGIN) / (double) side, 0, 1);
            // Only the lower left half of the square is climate that exists: downfall cannot pass temperature.
            drag = new double[]{x, Math.max(x, y)};
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int side = side();
            BufferedImage image = tints.colormap(foliageMap);
            // Only the lower left half is climate that exists, so the map is that triangle.
            Polygon triangle = new Polygon(new int[]{MARGIN, MARGIN, MARGIN + side},
                    new int[]{MARGIN, MARGIN + side, MARGIN + side}, 3);
            Shape old = g.getClip();
            g.clip(triangle);
            if (image != null) {
                g.drawImage(image, MARGIN, MARGIN, side, side, null);
            } else {
                g.setColor(UIManager.getColor("Panel.background").darker());
                g.fillRect(MARGIN, MARGIN, side, side);
                g.setColor(UiParts.MUTED);
                g.drawString("Color maps not found", MARGIN + 8, MARGIN + side - 30);
            }
            g.setClip(old);
            g.setColor(new Color(0, 0, 0, 120));
            g.draw(triangle);
            g.setColor(UiParts.MUTED);
            g.drawString("hot", MARGIN + 2, MARGIN - 1);
            g.drawString("cold", MARGIN + side - 26, MARGIN + side + 12);
            g.drawString("dry", MARGIN - 7, MARGIN + side + 12);
            for (String biome : Biomes.mapped()) {
                double[] at = Biomes.position(biome);
                swatch(g, biome, MARGIN + (int) (at[0] * side) - DOT / 2, MARGIN + (int) (at[1] * side) - DOT / 2, DOT, DOT,
                        true, biome.equals(current));
            }
            if (drag != null) {
                int x = MARGIN + (int) (drag[0] * side);
                int y = MARGIN + (int) (drag[1] * side);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2f));
                g.drawLine(x - 9, y, x + 9, y);
                g.drawLine(x, y - 9, x, y + 9);
                String nearest = Biomes.nearest(drag[0], drag[1]);
                g.setColor(new Color(0, 0, 0, 200));
                g.fillRoundRect(MARGIN + 4, MARGIN + side - 44, g.getFontMetrics().stringWidth(shortName(nearest)) + 12, 18,
                        8, 8);
                g.setColor(Color.WHITE);
                g.drawString(shortName(nearest), MARGIN + 10, MARGIN + side - 31);
            }
            g.dispose();
        }
    }

    /**
     * One chip for each biome with colors of its own, which no spot on the color map gives.
     */
    private final class Chips extends JComponent {
        private static final int WIDTH = 104;
        private static final int HEIGHT = 22;

        Chips() {
            setToolTipText("Biomes with colors of their own, such as swamp: pick one here");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    List<String> all = Biomes.special();
                    int index = indexAt(event.getX(), event.getY());
                    if (index >= 0 && index < all.size() && !all.get(index).equals(current)) {
                        chosen.accept(all.get(index));
                    }
                }
            });
        }

        private int columns() {
            return Math.max(1, (getWidth() + CHIP_GAP) / (WIDTH + CHIP_GAP));
        }

        private int indexAt(int x, int y) {
            int column = x / (WIDTH + CHIP_GAP);
            int row = y / (HEIGHT + CHIP_GAP);
            return column < columns() ? row * columns() + column : -1;
        }

        @Override
        public Dimension getPreferredSize() {
            int columns = columns();
            int rows = (Biomes.special().size() + columns - 1) / columns;
            return new Dimension(260, rows * (HEIGHT + CHIP_GAP) + 4);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            List<String> all = Biomes.special();
            int columns = columns();
            for (int i = 0; i < all.size(); i++) {
                int x = 2 + i % columns * (WIDTH + CHIP_GAP);
                int y = 2 + i / columns * (HEIGHT + CHIP_GAP);
                swatch(g, all.get(i), x, y, WIDTH - 4, HEIGHT - 4, false, all.get(i).equals(current));
                String name = shortName(all.get(i));
                g.setFont(g.getFont().deriveFont(10f));
                g.setColor(new Color(0, 0, 0, 150));
                g.fillRect(x + 1, y + HEIGHT - 12, WIDTH - 6, 9);
                g.setColor(Color.WHITE);
                g.drawString(name, x + 4, y + HEIGHT - 5);
            }
            g.dispose();
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Short.MAX_VALUE, getPreferredSize().height);
        }
    }
}
