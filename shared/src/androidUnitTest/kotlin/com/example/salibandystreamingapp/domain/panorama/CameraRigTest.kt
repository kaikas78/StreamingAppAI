package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CameraRigTest {

    private val base = PanoramaParams(hfovDeg = 72f, yawSeparationDeg = 55f, remoteRollDeg = 3f)

    @Test
    fun `two phones keep the old behaviour`() {
        val p = CameraRig().applyTo(base)
        assertEquals(72f, p.hfovDeg); assertEquals(72f, p.remoteHfovDeg)
        assertEquals(LensType.RECTILINEAR, p.mainLens); assertEquals(LensType.RECTILINEAR, p.remoteLens)
        assertTrue(p.mainEnabled && p.remoteEnabled)
        assertEquals(55f, p.yawSeparationDeg); assertEquals(3f, p.remoteRollDeg)
    }

    @Test
    fun `action camera over HDMI alone is a fisheye in the main slot`() {
        val rig = CameraRig(CameraSetup.ACTION_CAM, ActionCamLink.HDMI, actionCamHfovDeg = 150f)
        val p = rig.applyTo(base)
        assertEquals(CameraRig.MainSlot.USB_CAMERA, rig.mainSlot)
        assertEquals(CameraRig.RemoteSlot.NONE, rig.remoteSlot)
        assertTrue(rig.needsUsbCamera && rig.isSingleCamera)
        assertEquals(150f, p.hfovDeg); assertEquals(LensType.FISHEYE, p.mainLens)
        assertFalse(p.remoteEnabled)
    }

    @Test
    fun `action camera over WiFi alone uses the remote slot`() {
        val rig = CameraRig(CameraSetup.ACTION_CAM, ActionCamLink.WIFI)
        val p = rig.applyTo(base)
        assertEquals(CameraRig.RemoteSlot.ACTION_CAM_WIFI, rig.remoteSlot)
        assertFalse(p.mainEnabled); assertTrue(p.remoteEnabled)
        assertEquals(LensType.FISHEYE, p.remoteLens)
        assertFalse(rig.needsUsbCamera)
    }

    @Test
    fun `action camera plus phone over WiFi puts this phone in the main slot`() {
        val rig = CameraRig(CameraSetup.ACTION_CAM_PLUS_PHONE, ActionCamLink.WIFI, actionCamHfovDeg = 140f)
        val p = rig.applyTo(base)
        assertEquals(CameraRig.MainSlot.PHONE_CAMERA, rig.mainSlot)
        assertEquals(72f, p.hfovDeg); assertEquals(LensType.RECTILINEAR, p.mainLens)
        assertEquals(140f, p.remoteHfovDeg); assertEquals(LensType.FISHEYE, p.remoteLens)
        assertFalse(rig.isSingleCamera)
    }

    @Test
    fun `action camera plus phone over HDMI uses the camera phone as helper`() {
        val rig = CameraRig(CameraSetup.ACTION_CAM_PLUS_PHONE, ActionCamLink.HDMI)
        val p = rig.applyTo(base)
        assertEquals(CameraRig.RemoteSlot.CAMERA_PHONE, rig.remoteSlot)
        assertEquals(LensType.FISHEYE, p.mainLens); assertEquals(72f, p.remoteHfovDeg)
    }

    @Test
    fun `distortion-corrected action camera is rectilinear`() {
        val p = CameraRig(CameraSetup.ACTION_CAM, ActionCamLink.HDMI, actionCamFisheye = false).applyTo(base)
        assertEquals(LensType.RECTILINEAR, p.mainLens)
    }

    @Test
    fun `split gives back the calibration and the action camera FOV`() {
        val rig = CameraRig(CameraSetup.ACTION_CAM_PLUS_PHONE, ActionCamLink.HDMI, actionCamHfovDeg = 150f)
        val edited = rig.applyTo(base).copy(hfovDeg = 145f, remoteHfovDeg = 68f, yawSeparationDeg = 61f)
        val (newBase, newRig) = rig.split(edited, base)
        assertEquals(68f, newBase.hfovDeg)           // phone FOV
        assertEquals(61f, newBase.yawSeparationDeg)
        assertEquals(145f, newRig.actionCamHfovDeg)
        assertEquals(edited, newRig.applyTo(newBase))
    }

    @Test
    fun `split for two phones round-trips`() {
        val rig = CameraRig()
        val edited = rig.applyTo(base).copy(hfovDeg = 66f, remoteHfovDeg = 66f, remotePitchDeg = 2f)
        val (newBase, newRig) = rig.split(edited, base)
        assertEquals(66f, newBase.hfovDeg)
        assertEquals(edited, newRig.applyTo(newBase))
    }
}
