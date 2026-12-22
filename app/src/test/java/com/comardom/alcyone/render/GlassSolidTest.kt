package com.comardom.alcyone.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSolidTest {
    private val solid = GlassSolid(160f, 120f, Point(240f, 300f), glassPerspective(1f))

    @Test fun allSixFacesShareEightVertices() {
        val faces = solid.outerWalls + solid.innerWalls + solid.front + solid.back
        assertEquals(Side.entries.toSet(), faces.map { it.side }.toSet())
        val points = faces.flatMap { listOf(it.a, it.b, it.c, it.d) }
        assertEquals(8, points.distinct().size)
        assertTrue(points.groupingBy { it }.eachCount().values.all { it == 3 })
    }

    @Test fun innerWallsMeetOnOneDiagonalWithNoOverlap() {
        val (top, left) = solid.innerWalls
        assertEquals(top.a, left.a)
        assertEquals(top.d, left.b)
        fun side(p: Point) = top.d.x * p.y - top.d.y * p.x
        assertTrue(side(top.b) < 0 && side(top.c) < 0)
        assertTrue(side(left.c) > 0 && side(left.d) > 0)
    }

    @Test fun rightAndBottomWallsShareAnEdge() {
        val (right, bottom) = solid.outerWalls
        assertEquals(right.c, bottom.c)
        assertEquals(right.d, bottom.b)
        assertTrue(right.c.x > right.d.x && right.c.y > right.d.y)
    }

    @Test fun lightingTracksScreenCentreAcrossBothAxes() {
        val upperLeft = screenLight(400f, 800f, Point(50f, 100f))
        val lowerRight = screenLight(400f, 800f, Point(350f, 700f))
        val centre = screenLight(400f, 800f, Point(200f, 400f))
        assertEquals(Vertex(0f, 0f, 1f), centre)
        assertTrue(Side.Front.light(centre, false) > Side.Front.light(upperLeft, false))
        assertTrue(Side.Right.light(upperLeft, false) > Side.Right.light(lowerRight, false))
        assertEquals(Side.Right.light(upperLeft, false), Side.Left.light(lowerRight, false), .001f)
        assertEquals(upperLeft, screenLight(800f, 1600f, Point(100f, 200f)))
        val direction = lowerRight
        assertTrue(Side.Left.light(direction, false) > Side.Right.light(direction, false))
        assertTrue(Side.Top.light(direction, false) > Side.Bottom.light(direction, false))
        assertEquals(Side.Bottom.light(direction, false), Side.Top.light(direction, true), .001f)
    }

    @Test fun rotatingWallKeepsContinuousLightingAsTheBackComesIntoView() {
        val direction = screenLight(400f, 800f, Point(230f, 300f))
        val mid = kotlin.math.PI.toFloat() / 2
        assertEquals(Side.Left.light(direction, false, mid - .001f), Side.Left.light(direction, false, mid + .001f), .001f)
        assertEquals(Side.Right.light(direction, false), Side.Left.light(direction, false, mid * 2), .001f)
    }

    @Test fun viewerAtScreenCentreSelectsOnlyTheNearWalls() {
        fun visible(x: Float, y: Float) =
            GlassSolid(160f, 120f, Point(x, y), .035f).outerWalls.map { it.side }.toSet()
        assertEquals(setOf(Side.Right, Side.Bottom), visible(240f, 300f))
        assertEquals(setOf(Side.Left, Side.Top), visible(-80f, -180f))
        assertEquals(setOf(Side.Top), visible(80f, -180f))
        assertEquals(setOf(Side.Right), visible(240f, 60f))
        assertTrue(visible(80f, 60f).isEmpty())
    }

    @Test fun centredSlotShowsFourWallsAndAnInsetFloor() {
        val shape = GlassSolid(160f, 120f, Point(80f, 60f), .035f)
        assertEquals(4, shape.innerWalls.size)
        assertTrue(shape.back.a.x > 0 && shape.back.a.y > 0)
        assertEquals(160f, shape.back.a.x + shape.back.c.x, .001f)
        assertEquals(120f, shape.back.a.y + shape.back.c.y, .001f)
    }

    @Test fun baseStaysRegisteredDuringLiftFromAnyPartOfTheScreen() {
        val eye = Point(200f, 400f)
        for (zoom in listOf(.05f, .4f, 1f, 2f, 20f)) {
            for (lift in listOf(0f, .1f, .5f, 1f)) {
                val ratio = glassPerspective(zoom) * lift
                for (corner in listOf(Point(0f, 70f), Point(240f, 600f), Point(120f, 340f))) {
                    val front = corner.raisedAbout(eye, ratio)
                    val localEye = Point(eye.x - front.x, eye.y - front.y)
                    val shape = GlassSolid(160f * (1 + ratio), 120f * (1 + ratio), localEye, ratio)
                    assertEquals(corner.x, front.x + shape.back.a.x, .001f)
                    assertEquals(corner.y, front.y + shape.back.a.y, .001f)
                    assertEquals(corner.x + 160f, front.x + shape.back.c.x, .001f)
                    assertEquals(corner.y + 120f, front.y + shape.back.c.y, .001f)
                }
            }
        }
    }
}
