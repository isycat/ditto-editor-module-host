package com.isycat.editormodule.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class HumanisedTest {
    @Test
    fun namesSplitWhereCaseOrDigitsChangeAndKeepAcronyms() {
        assertEquals("Base color", humanised("baseColor"))
        assertEquals("Base color", humanised("base_color"))
        assertEquals("Color 1", humanised("color1"))
        assertEquals("Color 1 saturation offset", humanised("Color1SaturationOffset"))
        assertEquals("CB 3 as emissive noise mask", humanised("CB3AsEmissiveNoiseMask_"))
        assertEquals("RVT contrast", humanised("RVTContrast"))
        assertEquals("AORM", humanised("AORM"))
        assertEquals("Use AORM", humanised("UseAORM"))
        assertEquals("Emissive noise", humanised("EmissiveNoise_"))
        assertEquals("Wing speed hz", humanised("WingSpeedHz"))
    }
}
