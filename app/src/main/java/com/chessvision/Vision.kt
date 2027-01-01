package com.chessvision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs

class Vision {
    private class Shape(val mask: Mat, val brightness: Double)
    private val templates = mutableListOf<Pair<Char, Shape>>()
    val learned get() = templates.isNotEmpty()

    /** Finds the largest square-ish quadrilateral and returns it top-down, 400x400 gray. */
    fun board(bitmap: Bitmap): Mat? {
        val src = Mat(); Utils.bitmapToMat(bitmap, src)
        val gray = Mat(); Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
        // Border lets boards that touch the screen edges form a closed contour
        Core.copyMakeBorder(gray, gray, 10, 10, 10, 10, Core.BORDER_CONSTANT, Scalar(0.0))
        val edges = Mat(); Imgproc.Canny(gray, edges, 40.0, 120.0)
        Imgproc.dilate(edges, edges, Mat())
        val contours = mutableListOf<MatOfPoint>()
        Imgproc.findContours(edges, contours, Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        var best: Array<Point>? = null
        var bestArea = gray.total() * 0.15
        for (c in contours) {
            val curve = MatOfPoint2f(*c.toArray())
            val quad = MatOfPoint2f()
            Imgproc.approxPolyDP(curve, quad, 0.02 * Imgproc.arcLength(curve, true), true)
            val area = abs(Imgproc.contourArea(quad))
            val box = Imgproc.boundingRect(c)
            if (quad.total() == 4L && area > bestArea && box.width.toDouble() / box.height in 0.85..1.18) {
                best = quad.toArray(); bestArea = area
            }
        }
        val q = best ?: return null
        val corners = MatOfPoint2f(
            q.minBy { it.x + it.y }, q.maxBy { it.x - it.y },
            q.maxBy { it.x + it.y }, q.minBy { it.x - it.y })
        val target = MatOfPoint2f(Point(0.0, 0.0), Point(400.0, 0.0), Point(400.0, 400.0), Point(0.0, 400.0))
        val out = Mat()
        Imgproc.warpPerspective(gray, out, Imgproc.getPerspectiveTransform(corners, target), Size(400.0, 400.0))
        return out
    }

    private fun shape(board: Mat, row: Int, col: Int): Shape? {
        val cell = board.submat(Rect(col * 50 + 6, row * 50 + 6, 38, 38))
        val edges = Mat(); Imgproc.Canny(cell, edges, 40.0, 120.0)
        Imgproc.dilate(edges, edges, Mat())
        val contours = mutableListOf<MatOfPoint>()
        Imgproc.findContours(edges, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val mask = Mat.zeros(cell.size(), CvType.CV_8UC1)
        Imgproc.drawContours(mask, contours, -1, Scalar(255.0), -1)
        if (Core.countNonZero(mask) < 150) return null
        return Shape(mask, Core.mean(cell, mask).`val`[0])
    }

    /** The board must show the starting position, White at the bottom. */
    fun learn(board: Mat) {
        templates.clear()
        val back = "rnbqkbnr"
        for (c in 0..7) listOf(0 to back[c], 1 to 'p', 6 to 'P', 7 to back[c].uppercaseChar())
            .forEach { (r, piece) -> shape(board, r, c)?.let { templates += piece to it } }
        if (templates.size != 32) templates.clear()
    }

    /** Returns the piece-placement part of a FEN, or null if implausible. */
    fun read(board: Mat, flipped: Boolean): String? {
        val grid = CharArray(64) { i ->
            val s = shape(board, i / 8, i % 8) ?: return@CharArray '1'
            val white = templates.filter { it.first.isUpperCase() }.map { it.second.brightness }.average()
            val black = templates.filter { it.first.isLowerCase() }.map { it.second.brightness }.average()
            val isWhite = abs(s.brightness - white) < abs(s.brightness - black)
            templates.filter { it.first.isUpperCase() == isWhite }.minBy {
                val diff = Mat(); Core.bitwise_xor(s.mask, it.second.mask, diff)
                Core.countNonZero(diff)
            }.first
        }
        if (flipped) grid.reverse()
        if (grid.count { it == 'K' } != 1 || grid.count { it == 'k' } != 1) return null
        return grid.concatToString().chunked(8).joinToString("/") { rank ->
            Regex("1+").replace(rank) { it.value.length.toString() }
        }
    }
}
