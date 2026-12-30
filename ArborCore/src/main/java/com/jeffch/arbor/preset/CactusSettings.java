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
 * A cactus: stems one block thick, with arms that leave a stem sideways and then turn straight up. Its body is the
 * preset's log block, and its flowers and the plants around its foot are the preset's plant layers.
 *
 * @param height         Tallest a stem grows, in blocks.
 * @param heightVariance Most a cactus, and each of its stems, falls short of that height, as a fraction.
 * @param stems          Stems from the ground.
 * @param stemSpread     How far the stems stand from the middle, in blocks; more when they would not fit.
 * @param lean           Most a stem leans, in degrees. Several stems lean outward.
 * @param arms           Most arms on one stem.
 * @param armsFrom       Lowest place for an arm, as a share of the stem's height.
 * @param armsTo         Highest place for an arm, as a share of the stem's height.
 * @param armReach       Usual clear blocks between a stem and its arms; some stand closer, or further out where there is no room.
 * @param armRise        How high the tallest arm tips reach, as a share of the stem's height.
 * @param offshoots      Chance that an arm grows a smaller arm of its own.
 * @param droop          Chance that an arm hangs down before it turns up.
 * @param diagonal       Chance that a stem or arm turns up or down without a corner block, so the two blocks meet only at an edge.
 */
public record CactusSettings(int height, double heightVariance, int stems, double stemSpread, double lean, int arms,
                             double armsFrom, double armsTo, int armReach, double armRise, double offshoots,
                             double droop, double diagonal) {
}
