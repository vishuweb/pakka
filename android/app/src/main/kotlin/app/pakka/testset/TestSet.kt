package app.pakka.testset

import app.pakka.audio.AudioCapture
import app.pakka.camera.DisplayCapture

/**
 * A18 Step 3: the consented test set (spec A0, FR-PRIV-3). Only the eval build has one ([TestSetBuild]); the release
 * and debug builds have none, so their camera frames are never written anywhere.
 */
interface TestSet : DisplayCapture, AudioCapture {
    /** The AC owner agreed, and no people are in the camera's view. */
    fun switchOn()

    fun switchOff()

    fun status(): String
}
