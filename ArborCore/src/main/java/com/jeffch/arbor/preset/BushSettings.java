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

package com.jeffch.arbor.preset;

/**
 * A bush: a ragged patch of ground cover, grown outward from one point. Its plants are the preset's plant layers, and
 * its fence and leaf blocks the preset's blocks.
 *
 * @param size       Radius of the patch in blocks on flat, open ground.
 * @param sprawl     0 is one tight patch; higher grows ragged, sends runners further and covers more ground.
 * @param coverage   Scales every plant layer's chance over the patch.
 * @param height     Tallest the woody growth and leaf mounds stand, in blocks. Plants on top may add one, up to three in all.
 * @param branches   Share of columns that start a clump of twigs for leaves to grow around.
 * @param fences     Share of those clumps whose wood shows, as fences and gates.
 * @param leafAmount How full the leaves around the twigs are; 0 for none.
 */
public record BushSettings(double size, double sprawl, double coverage, int height, double branches,
                           double fences, double leafAmount) {
    public BushSettings withSprawl(double value) {
        return new BushSettings(size, value, coverage, height, branches, fences, leafAmount);
    }
}
