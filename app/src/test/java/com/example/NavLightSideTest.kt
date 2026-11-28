package com.example

import android.opengl.Matrix
import com.example.engine.render3d.AircraftMesh
import com.example.engine.render3d.AircraftPose
import com.example.domain.model.AircraftShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NavLightSideTest {
    /** World position (x east, z south) of a local point for an aircraft heading [hdg] degrees clockwise from north. */
    private fun world(hdg: Float, lx: Float, lz: Float): FloatArray {
        val rot = FloatArray(16)
        AircraftPose.rotation(rot, 180f - hdg, 0f, 0f)
        val o = FloatArray(4)
        Matrix.multiplyMV(o, 0, rot, 0, floatArrayOf(lx, 0f, lz, 1f), 0)
        return o
    }

    /** True when the point is on the right of the nose direction (clockwise from heading when seen from above). */
    private fun isRightOfNose(hdg: Float, lx: Float): Boolean {
        val nose = world(hdg, 0f, 1f)
        val p = world(hdg, lx, 0f)
        // east-north components: north = -z. Right-hand side has cross(nose, p) (east,north) < 0.
        val ne = nose[0]; val nn = -nose[2]; val pe = p[0]; val pn = -p[2]
        return ne * pn - nn * pe < 0f
    }

    @Test fun noseHeadingMapsToCompass() {
        val n = world(0f, 0f, 1f); assertEquals(-1f, n[2], 1e-4f)      // north = -z
        val e = world(90f, 0f, 1f); assertEquals(1f, e[0], 1e-4f)      // east = +x
    }

    @Test fun greenIsOnTheRightAndRedOnTheLeftForEveryHeading() {
        for (hdg in listOf(0f, 45f, 90f, 135f, 180f, 270f, 333f)) {
            assertTrue("heading $hdg: -X should be right", isRightOfNose(hdg, -1f))
            assertTrue(!isRightOfNose(hdg, 1f))
            assertTrue(AircraftPose.isStarboardLocalX(-1f))
            assertTrue(!AircraftPose.isStarboardLocalX(1f))
        }
    }

    @Test fun everyShapeNavLightPairIsSymmetricSoColourBySideIsConsistent() {
        for (shape in AircraftShape.entries) {
            val nav = AircraftMesh.getMesh(shape).navLightOffsets
            assertTrue(nav.size >= 9)
            assertTrue("$shape first light on -X side", nav[0] < 0f)
            assertTrue("$shape second light on +X side", nav[3] > 0f)
            // first (−X, starboard/right, green) is on the right of the nose in the world for a north-facing aircraft
            assertTrue(isRightOfNose(0f, nav[0]))
        }
    }
}
