package com.example.campusnav.depth

import org.junit.Assert.*
import org.junit.Test

class CoordinateTranslationTest {
    @Test fun subtractsOriginFromDestinationWithSigns() {
        assertEquals(MetricPoint(-4.0, 6.0), coordinateTranslation(MetricPoint(9.0, 2.0), MetricPoint(5.0, 8.0)))
        assertEquals(MetricPoint(0.0, 0.0), coordinateTranslation(MetricPoint(1.0, 2.0), MetricPoint(1.0, 2.0)))
    }

    @Test fun missingOrInvalidCoordinatesDoNotInventTranslation() {
        assertNull(coordinateTranslation(null, MetricPoint(1.0, 2.0)))
        assertNull(coordinateTranslation(MetricPoint(1.0, 2.0), null))
        assertNull(coordinateTranslation(MetricPoint(Double.NaN, 2.0), MetricPoint(1.0, 2.0)))
    }
}
